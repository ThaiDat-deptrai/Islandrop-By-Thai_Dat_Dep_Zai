package vn.islanddrop;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;

/**
 * Đồng bộ ghi chú, nhắc nhở, cài đặt (và bộ nhớ tạm nếu bật) với Atoll trên Windows qua 1 kho GitHub RIÊNG TƯ —
 * đặc tả: HomeGlass/docs/thong-bao-dao.md, Phần 2. GitHub REST "Contents" (không cần git), gộp TỪNG MỤC
 * (updated lớn hơn thắng, bằng nhau giữ bản GitHub, bia mộ deleted giữ 30 ngày), chỉ ghi khi nội dung khác.
 * Mã GitHub chỉ lưu trong SharedPreferences riêng của app; không ghi mã hay nội dung vào log.
 */
final class GitSync {

    private GitSync() {}

    // ---------------------------------------------------------------- cài đặt

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return p(c).getBoolean("gs_on", false);
    }

    static boolean clipsOn(Context c) {
        return p(c).getBoolean("gs_clips", false);
    }

    static String owner(Context c) {
        return p(c).getString("gs_owner", "");
    }

    static String repo(Context c) {
        return p(c).getString("gs_repo", "island-sync");
    }

    static boolean hasToken(Context c) {
        return !p(c).getString("gs_token", "").isEmpty();
    }

    static void save(Context c, boolean on, String owner, String repo, String token, boolean clips) {
        SharedPreferences.Editor e = p(c).edit().putBoolean("gs_on", on).putString("gs_owner", owner.trim())
                .putString("gs_repo", repo.trim()).putBoolean("gs_clips", clips).putBoolean("gs_auth_bad", false);
        if (token != null) e.putString("gs_token", token.trim());   // null = giữ mã cũ
        e.apply();
    }

    private static volatile String status = "";

    static String statusText(Context c) {
        if (!enabled(c)) return "Đang tắt";
        if (owner(c).isEmpty() || repo(c).isEmpty() || !hasToken(c)) return "Chưa nhập đủ chủ kho / tên kho / mã";
        if (p(c).getBoolean("gs_auth_bad", false)) return "Mã GitHub hết hạn hoặc sai quyền";
        if (!status.isEmpty()) return status;
        long at = p(c).getLong("gs_last", 0);
        return at == 0 ? "Chưa đồng bộ lần nào" : "Đồng bộ lần cuối " + PanelView.ago(at);
    }

    // ---------------------------------------------------------------- lịch đồng bộ

    private static HandlerThread thread;
    private static Handler worker;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Context app;
    private static final Runnable RUN = GitSync::syncNow;
    private static final Runnable PERIODIC = new Runnable() {
        @Override
        public void run() {
            syncNow();
            if (worker != null) worker.postDelayed(this, 15 * 60_000L);   // mỗi 15 phút
        }
    };

    /** DropService khởi động: đồng bộ ngay rồi mỗi 15 phút. */
    static synchronized void start(Context c) {
        app = c.getApplicationContext();
        if (thread == null) {
            thread = new HandlerThread("gitsync", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            thread.start();
            worker = new Handler(thread.getLooper());
        }
        worker.removeCallbacks(PERIODIC);
        worker.postDelayed(PERIODIC, 3000);
    }

    static synchronized void stop() {
        if (thread != null) thread.quitSafely();
        thread = null;
        worker = null;
    }

    /** Có sửa đổi: chờ 10 s (gộp nhiều lần sửa) rồi đồng bộ. */
    static synchronized void changed(Context c) {
        if (app == null) app = c.getApplicationContext();
        if (worker == null || !enabled(c)) return;
        worker.removeCallbacks(RUN);
        worker.postDelayed(RUN, 10_000);
    }

    /** Nút "Đồng bộ ngay". */
    static synchronized void requestNow(Context c) {
        app = c.getApplicationContext();
        p(c).edit().putBoolean("gs_auth_bad", false).apply();
        if (worker == null) start(c);
        worker.removeCallbacks(RUN);
        worker.post(RUN);
    }

    // ---------------------------------------------------------------- một lượt đồng bộ (luồng nền)

    private static void syncNow() {
        Context c = app;
        if (c == null || !enabled(c) || owner(c).isEmpty() || repo(c).isEmpty() || !hasToken(c)
                || p(c).getBoolean("gs_auth_bad", false)) return;
        status = "Đang đồng bộ…";
        try {
            syncItems(c, "notes.json", Store.NOTES, false);
            syncItems(c, "reminders.json", Store.REMINDERS, true);
            if (clipsOn(c)) syncItems(c, "clips.json", Store.CLIPS, false);
            syncSettings(c);
            p(c).edit().putLong("gs_last", System.currentTimeMillis()).apply();
            status = "";
            L.i(c, "Đồng bộ GitHub: xong");
        } catch (AuthError e) {
            p(c).edit().putBoolean("gs_auth_bad", true).apply();
            status = "";
            L.i(c, "Đồng bộ GitHub: mã hết hạn hoặc sai quyền → dừng");
        } catch (Exception e) {
            status = "Lỗi mạng, sẽ thử lại (" + e.getClass().getSimpleName() + ")";
            L.i(c, "Đồng bộ GitHub: lỗi " + e.getClass().getSimpleName());
        }
    }

    /** Ghi chú / nhắc nhở / bộ nhớ tạm: đọc → gộp từng mục → lưu máy → ghi GitHub nếu khác (thử lại tối đa 3 lần). */
    private static void syncItems(Context c, String file, String key, boolean reminders) throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            Remote r = get(c, file);
            Map<String, JSONObject> merged = new HashMap<>();
            for (JSONObject o : r.items) merged.put(o.getString("id"), o);
            for (Store.Item it : Store.loadAll(c, key)) {
                JSONObject mine = toJson(it, reminders);
                JSONObject theirs = merged.get(it.gid);
                // chỉ 1 bên có → giữ; cả 2 → updated lớn hơn thắng; bằng nhau → bản GitHub
                if (theirs == null) {
                    merged.put(it.gid, mine);
                } else if (mine.getLong("updated") > theirs.optLong("updated", 0)) {
                    JSONObject m = new JSONObject(theirs.toString());   // giữ trường riêng của Atoll
                    java.util.Iterator<String> ks = mine.keys();
                    while (ks.hasNext()) {
                        String k = ks.next();
                        m.put(k, mine.get(k));
                    }
                    merged.put(it.gid, m);
                }
            }
            List<JSONObject> list = new ArrayList<>(merged.values());
            list.sort((a, b) -> Long.compare(b.optLong("created", b.optLong("due", 0)), a.optLong("created", a.optLong("due", 0))));
            applyLocal(c, key, list, reminders);
            String out = wrap(list);
            if (out.equals(wrap(r.items))) return;                     // giống bản vừa đọc: không ghi
            if (put(c, file, out, r.sha)) return;                      // 409/422: máy kia vừa ghi → đọc, gộp lại
        }
    }

    private static JSONObject toJson(Store.Item it, boolean reminders) throws Exception {
        JSONObject o = new JSONObject().put("id", it.gid).put("text", it.text).put("updated", it.updated)
                .put("deleted", it.deleted);
        if (reminders) o.put("due", it.time).put("done", it.time <= System.currentTimeMillis());
        else o.put("created", it.time);
        return o;
    }

    /** Ghi kết quả gộp vào máy (gồm bia mộ); nhắc nhở: đặt / huỷ báo thức theo kết quả. */
    private static void applyLocal(Context c, String key, List<JSONObject> list, boolean reminders) throws Exception {
        Map<String, Store.Item> old = new HashMap<>();
        for (Store.Item it : Store.loadAll(c, key)) old.put(it.gid, it);
        List<Store.Item> out = new ArrayList<>();
        for (JSONObject o : list) {
            String gid = o.getString("id");
            Store.Item prev = old.get(gid);
            long time = reminders ? o.optLong("due", 0) : o.optLong("created", o.optLong("updated", 0));
            long id = prev != null ? prev.id : localId(gid);
            Store.Item it = new Store.Item(id, time, o.optString("text", ""));
            it.gid = gid;
            it.updated = o.optLong("updated", time);
            it.deleted = o.optBoolean("deleted", false);
            out.add(it);
        }
        Store.saveAll(c, key, out, false);        // SharedPreferences + AlarmManager dùng được từ luồng nền
        if (reminders) Store.rescheduleAll(c);
    }

    /** Mã từ Atoll có thể không phải số: đổi ra số dương ổn định để dùng làm id trong máy. */
    private static long localId(String gid) {
        try {
            return Long.parseLong(gid);
        } catch (NumberFormatException e) {
            return 1_000_000_000_000_000L + (gid.hashCode() & 0x7fffffffL);
        }
    }

    // ---------------------------------------------------------------- cài đặt dùng chung (chỉ tên 2 app cùng hiểu)

    static final String[] SYNC_KEYS = {"theme", "aura", "character"};

    private static void syncSettings(Context c) throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            Remote r = get(c, "settings.json");
            Map<String, JSONObject> merged = new HashMap<>();
            for (JSONObject o : r.items) merged.put(o.getString("id"), o);   // tên lạ: giữ nguyên
            SharedPreferences sp = p(c);
            boolean changedLocal = false;
            for (String k : SYNC_KEYS) {
                long upd = sp.getLong("upd_" + k, 0);
                String val = sp.getString(k, null);
                JSONObject theirs = merged.get(k);
                if (theirs != null && theirs.optLong("updated", 0) >= upd && !theirs.optBoolean("deleted", false)) {
                    String v = String.valueOf(theirs.opt("value"));
                    if (!v.equals(val)) {
                        sp.edit().putString(k, v).putLong("upd_" + k, theirs.optLong("updated", 0)).apply();
                        changedLocal = true;
                    }
                } else if (val != null && upd > 0) {
                    merged.put(k, new JSONObject().put("id", k).put("value", val).put("updated", upd).put("deleted", false));
                }
            }
            if (changedLocal) {
                MAIN.post(() -> {
                    DropService svc = DropService.instance;
                    if (svc != null) {
                        svc.applySettings();
                        svc.applyCharacter();
                    }
                });
            }
            List<JSONObject> list = new ArrayList<>(merged.values());
            list.sort((a, b) -> a.optString("id").compareTo(b.optString("id")));
            String out = wrap(list);
            if (out.equals(wrap(r.items))) return;
            if (put(c, "settings.json", out, r.sha)) return;
        }
    }

    // ---------------------------------------------------------------- GitHub REST Contents

    private static final class Remote {
        final List<JSONObject> items = new ArrayList<>();
        String sha;
    }

    private static final class AuthError extends Exception {}

    /** Chuỗi so sánh / ghi: các mục sắp theo id cho ổn định (đỡ tạo commit thừa). */
    private static String wrap(List<JSONObject> items) throws Exception {
        List<JSONObject> s = new ArrayList<>(items);
        s.sort((a, b) -> a.optString("id").compareTo(b.optString("id")));
        JSONArray a = new JSONArray();
        for (JSONObject o : s) a.put(o);
        return new JSONObject().put("v", 1).put("items", a).toString(1);
    }

    private static String url(Context c, String file) {
        return "https://api.github.com/repos/" + owner(c) + "/" + repo(c) + "/contents/" + file;
    }

    private static HttpsURLConnection open(Context c, String file, String method) throws Exception {
        HttpsURLConnection h = (HttpsURLConnection) new URL(url(c, file)).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(10_000);
        h.setReadTimeout(15_000);
        h.setRequestProperty("Authorization", "Bearer " + p(c).getString("gs_token", ""));
        h.setRequestProperty("Accept", "application/vnd.github+json");
        h.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        h.setRequestProperty("User-Agent", "IslandDrop-sync");      // không kèm tên người dùng
        return h;
    }

    private static Remote get(Context c, String file) throws Exception {
        HttpsURLConnection h = open(c, file, "GET");
        try {
            int code = h.getResponseCode();
            Remote r = new Remote();
            if (code == 404) return r;                                // chưa có file = rỗng
            if (code == 401 || code == 403) throw new AuthError();
            if (code != 200) throw new java.io.IOException("GET " + code);
            JSONObject o = new JSONObject(read(h.getInputStream()));
            r.sha = o.optString("sha", null);
            String text = new String(Base64.decode(o.optString("content", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
            if (!text.trim().isEmpty()) {
                JSONArray a = new JSONObject(text).optJSONArray("items");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    JSONObject it = a.optJSONObject(i);
                    if (it != null && it.has("id")) r.items.add(it);
                }
            }
            return r;
        } finally {
            h.disconnect();
        }
    }

    /** @return true nếu ghi được; false nếu 409/422 (máy kia vừa ghi). */
    private static boolean put(Context c, String file, String content, String sha) throws Exception {
        HttpsURLConnection h = open(c, file, "PUT");
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        JSONObject body = new JSONObject().put("message", "sync IslandDrop")
                .put("content", Base64.encodeToString(content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        if (sha != null) body.put("sha", sha);
        try {
            try (OutputStream os = h.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = h.getResponseCode();
            if (code == 200 || code == 201) return true;
            if (code == 409 || code == 422) return false;
            if (code == 401 || code == 403) throw new AuthError();
            throw new java.io.IOException("PUT " + code);
        } finally {
            h.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = s.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }
}
