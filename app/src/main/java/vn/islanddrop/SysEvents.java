package vn.islanddrop;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Sự kiện hệ thống lên đảo — chuyển từ Atoll (PrivacyMonitor, HeadsetBattery, thông báo âm lượng / pin) theo kiểu
 * điện thoại, KHÔNG cần quyền mới:
 *  - đèn báo camera (chấm xanh) / micro (chấm cam) khi app khác đang dùng;
 *  - tai nghe có dây / Bluetooth vừa kết nối;
 *  - đổi chế độ chuông (im lặng / rung / chuông);
 *  - pin còn 20 % / 10 %, sạc đầy 100 %.
 * Mỗi mục bật / tắt trong app (Dynamic → Thông báo trên đảo).
 */
final class SysEvents {

    interface Sink {
        void onSysEvent(String emoji, String label, long ms);

        void onPrivacy(boolean camera, boolean mic);

        /** Chữ nhỏ góc phải lúc đảo rảnh: tốc độ mạng hoặc báo thức sắp reo ("" = không). */
        void onIdleInfo(String text);
    }

    private final Context ctx;
    private final Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private BroadcastReceiver receiver;
    private AudioDeviceCallback devCb;
    private AudioManager.AudioRecordingCallback recCb;
    private CameraManager.AvailabilityCallback camCb;
    private final Set<String> camsInUse = new HashSet<>();
    private boolean micInUse;
    private int lastRinger = -1, lastLevelWarned = 101;
    private boolean fullShown, ready;

    SysEvents(Context c, Sink sink) {
        ctx = c.getApplicationContext();
        this.sink = sink;
    }

    static SharedPreferences p(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    /** Mặc định: 4 mục cũ bật; mục mới (tốc độ mạng, cuộc gọi, lịch, dẫn đường) tắt — người dùng tự bật. */
    static boolean on(Context c, String key) {
        boolean def = !(key.equals("ev_net") || key.equals("ev_call") || key.equals("ev_calendar") || key.equals("ev_maps"));
        return p(c).getBoolean(key, def);
    }

    void start() {
        AudioManager am = ctx.getSystemService(AudioManager.class);
        lastRinger = am.getRingerMode();

        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(a)) onRinger(i.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1));
                else if (Intent.ACTION_BATTERY_CHANGED.equals(a)) onBattery(i);
                else refreshIdleInfo();                       // đổi báo thức / bật màn hình
            }
        };
        IntentFilter f = new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(android.app.AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
        else ctx.registerReceiver(receiver, f);

        // tai nghe: lần gọi đầu tiên liệt kê thiết bị đang có → bỏ qua (chỉ báo khi VỪA kết nối)
        devCb = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                if (!ready) return;
                for (AudioDeviceInfo d : added) {
                    if (!d.isSink() || !isHeadset(d.getType())) continue;
                    if (!on(ctx, "ev_headset")) return;
                    String name = String.valueOf(d.getProductName());
                    boolean bt = d.getType() != AudioDeviceInfo.TYPE_WIRED_HEADPHONES && d.getType() != AudioDeviceInfo.TYPE_WIRED_HEADSET
                            && d.getType() != AudioDeviceInfo.TYPE_USB_HEADSET;
                    sink.onSysEvent("🎧", (name.isEmpty() || name.equals(Build.MODEL) ? (bt ? "Tai nghe Bluetooth" : "Tai nghe") : name)
                            + " đã kết nối", 3500);
                    return;
                }
            }
        };
        am.registerAudioDeviceCallback(devCb, main);

        // micro: phiên ghi âm đang chạy (của bất kỳ app nào, ẩn danh) — không cần quyền
        recCb = new AudioManager.AudioRecordingCallback() {
            @Override
            public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                micInUse = configs != null && !configs.isEmpty();
                privacy();
            }
        };
        am.registerAudioRecordingCallback(recCb, main);
        micInUse = !am.getActiveRecordingConfigurations().isEmpty();

        // camera: camera "không sẵn sàng" = có app đang mở
        camCb = new CameraManager.AvailabilityCallback() {
            @Override
            public void onCameraAvailable(String id) {
                camsInUse.remove(id);
                privacy();
            }

            @Override
            public void onCameraUnavailable(String id) {
                camsInUse.add(id);
                privacy();
            }
        };
        ctx.getSystemService(CameraManager.class).registerAvailabilityCallback(camCb, main);
        main.postDelayed(() -> ready = true, 1500);
        privacy();
        main.post(netTick);
    }

    // ---------------------------------------------------------------- báo thức sắp reo + tốc độ mạng

    private long lastRx = -1, lastRxAt;
    private String netText = "";

    /** Mỗi giây khi màn hình sáng (tắt màn hình: thưa lại 10 s), chỉ khi bật mục "Tốc độ mạng". */
    private final Runnable netTick = new Runnable() {
        @Override
        public void run() {
            boolean screen = ctx.getSystemService(android.os.PowerManager.class).isInteractive();
            if (on(ctx, "ev_net") && screen) {
                long rx = android.net.TrafficStats.getTotalRxBytes(), now = android.os.SystemClock.elapsedRealtime();
                if (lastRx >= 0 && rx >= lastRx && now > lastRxAt) {
                    double bps = (rx - lastRx) * 1000.0 / (now - lastRxAt);
                    netText = bps < 300 * 1024 ? "" : bps < 1024 * 1024
                            ? String.format(java.util.Locale.US, "↓ %d KB/s", Math.round(bps / 1024))
                            : String.format(java.util.Locale.US, "↓ %.1f MB/s", bps / 1048576.0);
                }
                lastRx = rx;
                lastRxAt = now;
            } else {
                netText = "";
                lastRx = -1;
            }
            refreshIdleInfo();
            // chỉ đo mỗi giây khi bật "Tốc độ mạng" và màn hình sáng; còn lại 1 phút/lần (cập nhật báo thức)
            if (receiver != null) main.postDelayed(this, on(ctx, "ev_net") && screen ? 1000 : 60_000);
        }
    };

    private void refreshIdleInfo() {
        String t = netText;
        if (t.isEmpty() && on(ctx, "ev_alarm")) {
            android.app.AlarmManager am = ctx.getSystemService(android.app.AlarmManager.class);
            android.app.AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
            long in = next == null ? -1 : next.getTriggerTime() - System.currentTimeMillis();
            if (in > 0 && in <= 12 * 3_600_000L) {                  // trong 12 giờ tới
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTimeInMillis(next.getTriggerTime());
                t = String.format(java.util.Locale.US, "⏰ %02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE));
            }
        }
        sink.onIdleInfo(t);
    }

    /** Người dùng vừa đổi công tắc: áp dụng ngay. */
    void poke() {
        main.removeCallbacks(netTick);
        main.post(netTick);
        privacy();
    }

    void stop() {
        main.removeCallbacks(netTick);
        try {
            if (receiver != null) ctx.unregisterReceiver(receiver);
            AudioManager am = ctx.getSystemService(AudioManager.class);
            if (devCb != null) am.unregisterAudioDeviceCallback(devCb);
            if (recCb != null) am.unregisterAudioRecordingCallback(recCb);
            if (camCb != null) ctx.getSystemService(CameraManager.class).unregisterAvailabilityCallback(camCb);
        } catch (RuntimeException ignored) {
            // đã gỡ
        }
        receiver = null;
        devCb = null;
        recCb = null;
        camCb = null;
    }

    private static boolean isHeadset(int t) {
        return t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_USB_HEADSET
                || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    private void privacy() {
        boolean show = on(ctx, "ev_privacy");
        sink.onPrivacy(show && !camsInUse.isEmpty(), show && micInUse);
    }

    private void onRinger(int mode) {
        if (mode < 0 || mode == lastRinger) return;
        lastRinger = mode;
        if (!ready || !on(ctx, "ev_ringer")) return;
        if (mode == AudioManager.RINGER_MODE_SILENT) sink.onSysEvent("🔕", "Im lặng", 2500);
        else if (mode == AudioManager.RINGER_MODE_VIBRATE) sink.onSysEvent("📳", "Rung", 2500);
        else sink.onSysEvent("🔔", "Đổ chuông", 2500);
    }

    private void onBattery(Intent i) {
        int lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (lv < 0) return;
        int pct = Math.round(lv * 100f / Math.max(1, sc));
        int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        boolean charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
        if (charging) {
            lastLevelWarned = 101;                                    // sạc rồi: lần sau tụt lại thì báo tiếp
            if (pct >= 100 && !fullShown) {
                fullShown = true;
                if (ready && on(ctx, "ev_battery")) sink.onSysEvent("🔋", "Đã sạc đầy", 4000);
            }
            return;
        }
        fullShown = false;
        int mark = pct <= 10 ? 10 : pct <= 20 ? 20 : 101;
        if (mark < lastLevelWarned) {
            lastLevelWarned = mark;
            if (mark <= 20 && ready && on(ctx, "ev_battery")) sink.onSysEvent("🪫", "Pin còn " + pct + "%", 5000);
        }
    }
}
