package vn.islanddrop;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Random;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Thông báo nhà thông minh (HomeGlass) lên đảo — đặc tả: HomeGlass/docs/thong-bao-dao.md, Phần 1.
 * Client MQTT 3.1.1 tối thiểu tự viết trên SSLSocket (không thư viện): TLS cổng 8883, KIỂM TRA tên máy chủ,
 * tài khoản CHỈ ĐỌC "island", chỉ nghe "hg/notify", không gửi gì lên. Một kết nối duy nhất trong DropService.
 * Mất kết nối: thử lại 2 s → tăng dần tới 5 phút; có mạng lại thì thử ngay. Sai tài khoản: dừng, báo trong cài đặt.
 * Không ghi mật khẩu hay nội dung tin vào log.
 */
final class HomeLink {

    // Địa chỉ máy chủ do người dùng nhập (không ghi cứng: mã nguồn công khai, mỗi nhà một máy chủ)
    static final int PORT = 8883, KEEPALIVE = 240;
    private static final String TOPIC = "hg/notify";

    static final int ST_OFF = 0, ST_CONNECTING = 1, ST_ON = 2, ST_BAD_AUTH = 3, ST_ERROR = 4, ST_NO_PASS = 5;

    interface Sink {
        /** level 0 info, 1 warn, 2 alarm. Gọi trên luồng chính. */
        void onHomeEvent(int level, String cat, String title, String text);
    }

    private static volatile int status = ST_OFF;
    private static volatile String statusDetail = "";

    static int status() {
        return status;
    }

    static String statusText() {
        switch (status) {
            case ST_CONNECTING: return "Đang kết nối…";
            case ST_ON: return "Đã kết nối — đang nghe thông báo nhà";
            case ST_BAD_AUTH: return "Sai tài khoản thông báo nhà (kiểm tra mật khẩu)";
            case ST_NO_PASS: return "Chưa nhập đủ máy chủ / mật khẩu";
            case ST_ERROR: return "Mất kết nối, sẽ thử lại" + (statusDetail.isEmpty() ? "" : " (" + statusDetail + ")");
            default: return "Đang tắt";
        }
    }

    // ---------------------------------------------------------------- cài đặt (SharedPreferences riêng của app)

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return p(c).getBoolean("hg_on", false);
    }

    static String user(Context c) {
        return p(c).getString("hg_user", "island");
    }

    /** Tên máy chủ MQTT (vd xxxx.emqxsl.com), cổng 8883 TLS. */
    static String host(Context c) {
        return p(c).getString("hg_host", "");
    }

    static boolean hasPassword(Context c) {
        return !p(c).getString("hg_pass", "").isEmpty();
    }

    static void save(Context c, boolean on, String host, String user, String pass) {
        String h = host.trim().replaceFirst("^(mqtts?|ssl|tls)://", "").replaceFirst(":\\d+$", "");
        SharedPreferences.Editor e = p(c).edit().putBoolean("hg_on", on).putString("hg_host", h)
                .putString("hg_user", user.trim());
        if (pass != null) e.putString("hg_pass", pass);   // null = giữ mật khẩu cũ
        e.apply();
    }

    private static String clientId(Context c) {
        String id = p(c).getString("hg_cid", null);
        if (id == null) {
            String a = "abcdefghijklmnopqrstuvwxyz0123456789";
            StringBuilder sb = new StringBuilder("island-android-");
            Random r = new Random();
            for (int i = 0; i < 6; i++) sb.append(a.charAt(r.nextInt(a.length())));
            id = sb.toString();
            p(c).edit().putString("hg_cid", id).apply();
        }
        return id;
    }

    // ---------------------------------------------------------------- vòng kết nối

    private final Context ctx;
    private final Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private volatile boolean running;
    private volatile Socket socket;
    private Thread thread;
    private ConnectivityManager.NetworkCallback netCb;
    private final ArrayDeque<String> seen = new ArrayDeque<>();

    HomeLink(Context c, Sink sink) {
        this.ctx = c.getApplicationContext();
        this.sink = sink;
    }

    /** Bật / tắt theo cài đặt (gọi lại sau khi người dùng đổi tài khoản → kết nối lại ngay). */
    void apply() {
        stop();
        if (!enabled(ctx)) {
            status = ST_OFF;
            return;
        }
        if (!hasPassword(ctx) || host(ctx).isEmpty()) {
            status = ST_NO_PASS;
            return;
        }
        running = true;
        final int g = ++gen;
        thread = new Thread(() -> loop(g), "homelink");
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        registerNetwork();
    }

    void stop() {
        running = false;
        gen++;
        unregisterNetwork();
        // đóng ở luồng nền: đóng SSLSocket có gửi gói TLS (cấm làm mạng trên luồng chính)
        Socket s = socket;
        socket = null;
        if (s != null) {
            new Thread(() -> {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // đã đóng
                }
            }, "homelink-close").start();
        }
        synchronized (lock) {
            lock.notifyAll();
        }
        thread = null;
    }

    /** Mỗi lần apply() tăng gen: luồng cũ thấy gen đổi thì thôi (không chạy song song 2 kết nối). */
    private volatile int gen;

    private boolean alive(int g) {
        return running && g == gen;
    }

    private void loop(int g) {
        long backoff = 2000;
        while (alive(g)) {
            status = ST_CONNECTING;
            long started = SystemClock.elapsedRealtime();
            try {
                session(g);                      // chỉ trả về khi mất kết nối
            } catch (BadAuth e) {
                status = ST_BAD_AUTH;
                L.i(ctx, "Thông báo nhà: máy chủ từ chối tài khoản → dừng thử");
                if (g == gen) running = false;
                break;
            } catch (Exception e) {
                if (!alive(g)) break;
                statusDetail = e.getClass().getSimpleName();
                L.i(ctx, "Thông báo nhà: mất kết nối (" + statusDetail + ")");
            } finally {
                if (g == gen) closeSocket();
            }
            if (!alive(g)) break;
            status = ST_ERROR;
            // đã chạy ổn > 1 phút thì lần thử lại bắt đầu lại từ 2 s
            if (SystemClock.elapsedRealtime() - started > 60_000) backoff = 2000;
            synchronized (lock) {
                try {
                    lock.wait(backoff);
                } catch (InterruptedException ignored) {
                    // dừng
                }
            }
            backoff = Math.min(300_000, backoff * 2);
        }
        if (g == gen && !running && status != ST_BAD_AUTH) status = ST_OFF;
    }

    private static final class BadAuth extends Exception {}

    private void session(int g) throws Exception {
        String host = host(ctx);
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, PORT), 10_000);
        SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, PORT, true);
        SSLParameters params = s.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");     // kiểm tra tên máy chủ trong chứng chỉ
        s.setSSLParameters(params);
        s.startHandshake();
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.getSession())) {
            throw new IOException("sai chứng chỉ máy chủ");
        }
        socket = s;
        s.setSoTimeout(30_000);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        // CONNECT: MQTT 3.1.1, clean session, tài khoản + mật khẩu, keepalive 240 s
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        str(b, "MQTT");
        b.write(4);
        b.write(0xC2);
        b.write(KEEPALIVE >> 8);
        b.write(KEEPALIVE & 255);
        str(b, clientId(ctx));
        str(b, user(ctx));
        str(b, p(ctx).getString("hg_pass", ""));
        send(out, 0x10, b.toByteArray());

        int[] h = readHeader(in);
        byte[] ack = readBody(in, h[1]);
        if (h[0] >> 4 != 2 || ack.length < 2) throw new IOException("không có CONNACK");
        int rc = ack[1] & 255;
        if (rc == 4 || rc == 5) throw new BadAuth();
        if (rc != 0) throw new IOException("CONNACK " + rc);

        // SUBSCRIBE hg/notify QoS 1
        b.reset();
        b.write(0);
        b.write(1);
        str(b, TOPIC);
        b.write(1);
        send(out, 0x82, b.toByteArray());

        status = ST_ON;
        statusDetail = "";
        L.i(ctx, "Thông báo nhà: đã kết nối");
        long lastSent = SystemClock.elapsedRealtime();
        long pingSent = 0;
        while (alive(g)) {
            int[] hd;
            try {
                hd = readHeader(in);
            } catch (SocketTimeoutException t) {
                long now = SystemClock.elapsedRealtime();
                if (pingSent > 0 && now - pingSent > 30_000) throw new IOException("không có PINGRESP");
                if (now - lastSent > KEEPALIVE * 900L) {          // ~90% keepalive: gửi PINGREQ
                    send(out, 0xC0, new byte[0]);
                    lastSent = now;
                    pingSent = now;
                }
                continue;
            }
            byte[] body = readBody(in, hd[1]);
            int type = hd[0] >> 4;
            if (type == 13) {                                       // PINGRESP
                pingSent = 0;
            } else if (type == 3) {                                 // PUBLISH
                int qos = (hd[0] >> 1) & 3;
                int tl = ((body[0] & 255) << 8) | (body[1] & 255);
                int i = 2 + tl;
                if (qos > 0) {
                    send(out, 0x40, new byte[]{body[i], body[i + 1]});   // PUBACK
                    lastSent = SystemClock.elapsedRealtime();
                    i += 2;
                }
                handle(new String(body, i, body.length - i, StandardCharsets.UTF_8));
            }
            // SUBACK (9) và loại khác: bỏ qua
        }
    }

    /** Đọc tin JSON: bỏ trùng id (nhớ 20), bỏ tin cũ hơn 10 phút; level / cat lạ dùng mặc định. */
    private void handle(String json) {
        try {
            JSONObject o = new JSONObject(json);
            String id = o.optString("id", "");
            if (!id.isEmpty()) {
                if (seen.contains(id)) return;
                seen.addLast(id);
                while (seen.size() > 20) seen.removeFirst();
            }
            long ts = o.optLong("ts", 0);
            if (ts > 1_600_000_000L && System.currentTimeMillis() / 1000 - ts > 600) return;
            String lv = o.optString("level", "info");
            int level = "alarm".equals(lv) ? 2 : "warn".equals(lv) ? 1 : 0;
            String cat = o.optString("cat", ""), title = o.optString("title", ""), text = o.optString("text", "");
            main.post(() -> sink.onHomeEvent(level, cat, title, text));
        } catch (Exception e) {
            L.d("Thông báo nhà: tin không đọc được");
        }
    }

    // ---------------------------------------------------------------- mạng có lại → thử ngay

    private void registerNetwork() {
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network n) {
                    if (status != ST_ON) {
                        synchronized (lock) {
                            lock.notifyAll();
                        }
                    }
                }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (RuntimeException ignored) {
            netCb = null;
        }
    }

    private void unregisterNetwork() {
        if (netCb == null) return;
        try {
            ctx.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(netCb);
        } catch (RuntimeException ignored) {
            // đã gỡ
        }
        netCb = null;
    }

    private void closeSocket() {
        Socket s = socket;
        socket = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // đã đóng
            }
        }
    }

    // ---------------------------------------------------------------- mã hoá gói MQTT

    private static void str(ByteArrayOutputStream b, String s) {
        byte[] d = s.getBytes(StandardCharsets.UTF_8);
        b.write(d.length >> 8);
        b.write(d.length & 255);
        b.write(d, 0, d.length);
    }

    private static void send(OutputStream out, int header, byte[] body) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(header);
        int len = body.length;
        do {                                                         // độ dài còn lại kiểu varint
            int d = len % 128;
            len /= 128;
            if (len > 0) d |= 128;
            b.write(d);
        } while (len > 0);
        b.write(body, 0, body.length);
        out.write(b.toByteArray());
        out.flush();
    }

    /** @return {byte đầu, độ dài còn lại} */
    private static int[] readHeader(InputStream in) throws IOException {
        int h = in.read();                       // hết giờ ở đây = chưa nhận gì → người gọi gửi PINGREQ
        if (h < 0) throw new EOFException();
        try {
            int len = 0, mul = 1, d;
            do {
                d = in.read();
                if (d < 0) throw new EOFException();
                len += (d & 127) * mul;
                mul *= 128;
                if (mul > 128 * 128 * 128 * 128) throw new IOException("độ dài sai");
            } while ((d & 128) != 0);
            return new int[]{h, len};
        } catch (SocketTimeoutException t) {
            throw new IOException("đứt giữa gói");   // không đọc tiếp dữ liệu lệch: kết nối lại
        }
    }

    private static byte[] readBody(InputStream in, int len) throws IOException {
        if (len > 256 * 1024) throw new IOException("tin quá lớn");
        byte[] b = new byte[len];
        int off = 0;
        try {
            while (off < len) {
                int n = in.read(b, off, len - off);
                if (n < 0) throw new EOFException();
                off += n;
            }
        } catch (SocketTimeoutException t) {
            throw new IOException("đứt giữa gói");
        }
        return b;
    }
}
