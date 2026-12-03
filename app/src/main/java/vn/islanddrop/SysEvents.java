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

    static boolean on(Context c, String key) {
        return p(c).getBoolean(key, true);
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
            }
        };
        IntentFilter f = new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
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
    }

    void stop() {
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
