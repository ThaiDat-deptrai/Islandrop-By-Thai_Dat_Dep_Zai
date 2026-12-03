package vn.islanddrop;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Giữ một cửa sổ overlay trong suốt ở mép trên màn hình.
 *  - Bình thường: KHÔNG nhận chạm, độ mờ 0.8 và không vẽ gì -> vô hình, không cản thao tác
 *    (Android cho chạm xuyên qua overlay có độ mờ &lt;= 0.8).
 *  - Khi có app bắt đầu kéo ảnh/tệp: bật nhận chạm, khay mọc ra từ camera.
 *  - Kéo xong: khay thu lại, trả chạm cho app bên dưới.
 */
public class DropService extends Service implements IslandView.Host {

    static volatile boolean running = false;
    /** Để dịch vụ Trợ năng (cùng tiến trình) gọi đảo hiện khay. Chỉ dùng trên luồng chính. */
    static volatile DropService instance;

    private static final float IDLE_ALPHA = 0.8f;

    private WindowManager wm;
    private IslandView island;
    private WindowManager.LayoutParams lp;
    private ShareTargets targets;

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        startAsForeground();
        wm = getSystemService(WindowManager.class);
        targets = new ShareTargets(this);
        targets.refreshAsync();
        if (!addIsland()) {
            stopSelf();
            return;
        }
        instance = this;
        L.i(this, "Đã bật IslandDrop");
        applyAlwaysIsland();
        Lyrics.track(MediaListener.current, IslandSettings.lyrics(this));
        applyHomeLink();
        GitSync.start(this);
        sysEvents = new SysEvents(this, sysSink);
        sysEvents.start();
        applyCallWatch();
        applyCalendar();
        // Nếu HiOS từng giết app, Trợ năng bị đánh dấu "Crashed" và không tự nối lại.
        new Handler(Looper.getMainLooper()).postDelayed(this::checkAccessibility, 6000);
        resumeIfPauseOver();
    }

    static final String ACTION_PAUSE_A11Y = "vn.islanddrop.PAUSE_A11Y";
    static final String ACTION_RESUME_A11Y = "vn.islanddrop.RESUME_A11Y";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_PAUSE_A11Y.equals(a)) pauseAccessibility();
        else if (ACTION_RESUME_A11Y.equals(a)) resumeAccessibility();
        return START_STICKY;
    }

    // ---------------------------------------------------------------- tạm tắt Trợ năng (app ngân hàng)

    private final Runnable resumeA11y = this::resumeAccessibility;

    /** Tắt Trợ năng 5 phút rồi tự bật lại (để đăng nhập app ngân hàng đòi tắt Trợ năng). */
    void pauseAccessibility() {
        if (!A11yToggle.setEnabled(this, false)) {
            // chưa có quyền tự bật/tắt: mở trang Trợ năng cho người dùng tự tắt
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                // không mở được
            }
            return;
        }
        long at = System.currentTimeMillis() + A11yToggle.PAUSE_MS;
        A11yToggle.setPausedUntil(this, at);
        main.removeCallbacks(resumeA11y);
        main.postDelayed(resumeA11y, A11yToggle.PAUSE_MS);
        android.widget.Toast.makeText(this, "Đã tắt Trợ năng — tự bật lại lúc " + A11yToggle.clock(at),
                android.widget.Toast.LENGTH_LONG).show();
        L.i(this, "Tạm tắt Trợ năng tới " + A11yToggle.clock(at));
        updateNotification();
    }

    /**
     * Mở app ngân hàng trong danh sách: tự tạm tắt (như nút "Tắt Trợ năng 5 phút") và báo trên đảo.
     * Không có quyền tự bật/tắt thì KHÔNG mở trang Cài đặt đè lên app ngân hàng — chỉ ghi log.
     */
    void pauseAccessibilityForBank(String pkg) {
        main.post(() -> {
            if (!A11yToggle.canToggle(this)) {
                L.i(this, "App ngân hàng mở nhưng chưa có quyền tự tắt Trợ năng (cần cấp qua máy tính)");
                return;
            }
            String name = pkg;
            try {
                android.content.pm.PackageManager pm = getPackageManager();
                name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
            } catch (Exception ignored) {
                // giữ tên gói
            }
            pauseAccessibility();
            showEvent("Tạm tắt Trợ năng cho " + name);
        });
    }

    void resumeAccessibility() {
        main.removeCallbacks(resumeA11y);
        A11yToggle.setPausedUntil(this, 0);
        A11yToggle.setEnabled(this, true);
        L.i(this, "Bật lại Trợ năng");
        updateNotification();
    }

    /** Sau khi app khởi động lại (máy khởi động lại / bị HiOS giết): hết giờ tạm tắt thì bật lại. */
    private void resumeIfPauseOver() {
        long at = A11yToggle.pausedUntil(this);
        if (at <= 0) return;
        long left = at - System.currentTimeMillis();
        if (left <= 0) resumeAccessibility();
        else main.postDelayed(resumeA11y, left);
    }

    @Override
    public void onDestroy() {
        running = false;
        if (instance == this) instance = null;
        if (homeLink != null) homeLink.stop();
        if (sysEvents != null) sysEvents.stop();
        if (phoneWatch != null) phoneWatch.stop();
        GitSync.stop();
        removeFly();
        removePill();
        if (island != null) {
            try {
                wm.removeViewImmediate(island);
            } catch (RuntimeException ignored) {
                // đã bị gỡ
            }
            island = null;
        }
        L.i(this, "Đã tắt IslandDrop");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static final String CHANNEL = "drop2";

    private void startAsForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.deleteNotificationChannel("drop");   // kênh cũ (mức MIN, bị gập nên khó thấy nút)
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, "IslandDrop đang chạy", NotificationManager.IMPORTANCE_LOW));
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
    }

    /** Thông báo thường trực, có nút tắt Trợ năng 5 phút / bật lại ngay. */
    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentTitle("IslandDrop đang chạy")
                .setContentIntent(open)
                .setOngoing(true);
        long at = A11yToggle.pausedUntil(this);
        if (at > System.currentTimeMillis()) {
            b.setContentText("Trợ năng đang tạm tắt — tự bật lại lúc " + A11yToggle.clock(at));
            b.addAction(action("Bật lại ngay", ACTION_RESUME_A11Y, 11));
        } else if (A11yToggle.isEnabled(this)) {
            b.setContentText("Vào app ngân hàng? Bấm \"Tắt Trợ năng 5 phút\"");
            b.addAction(action("Tắt Trợ năng 5 phút", ACTION_PAUSE_A11Y, 10));
        } else {
            b.setContentText("Trợ năng đang tắt (giữ ảnh / thẻ Sao chép tạm nghỉ)");
            b.addAction(action("Bật Trợ năng", ACTION_RESUME_A11Y, 11));
        }
        return b.build();
    }

    private Notification.Action action(String title, String act, int req) {
        PendingIntent pi = PendingIntent.getService(this, req,
                new Intent(this, DropService.class).setAction(act), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, title, pi).build();
    }

    void updateNotification() {
        try {
            getSystemService(NotificationManager.class).notify(1, buildNotification());
        } catch (RuntimeException ignored) {
            // không cập nhật được
        }
    }

    /** Trợ năng đã bật trong Cài đặt nhưng không chạy (bị hệ thống ngắt) -> nhắc người dùng bật lại. */
    static boolean accessibilityBroken(Context c) {
        // tắt bằng nút nhanh => không có trong Cài đặt => không tự bật lại (không "cãi" người dùng)
        return A11yToggle.isEnabled(c) && !ViewerWatcher.connected;
    }

    private static final long A11Y_CHECK_MS = 5 * 60 * 1000;

    private void checkAccessibility() {
        if (instance != this) return;
        Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(this::checkAccessibility, A11Y_CHECK_MS);   // kiểm tra định kỳ
        // bị buộc dừng => Android xoá mục Trợ năng; người dùng không hề tắt => bật lại
        if (!A11yToggle.isEnabled(this) && A11yToggle.wanted(this) && A11yToggle.pausedUntil(this) == 0) {
            if (A11yToggle.setEnabled(this, true)) L.i(this, "Trợ năng bị xoá do buộc dừng -> đã bật lại");
            return;
        }
        if (!accessibilityBroken(this)) return;
        if (tryReEnableAccessibility()) {
            // đợi hệ thống kết nối lại rồi xem đã ổn chưa
            h.postDelayed(() -> {
                if (accessibilityBroken(this)) notifyAccessibilityBroken();
                else L.i(this, "Đã tự bật lại Trợ năng thành công");
            }, 4000);
            return;
        }
        notifyAccessibilityBroken();
    }

    /**
     * Tự bật lại Trợ năng của chính IslandDrop: tắt rồi bật lại mục của mình trong
     * ENABLED_ACCESSIBILITY_SERVICES để hệ thống kết nối lại. Chỉ chạy được khi người dùng đã
     * cấp quyền WRITE_SECURE_SETTINGS qua máy tính (adb). Không đụng tới dịch vụ của app khác.
     */
    private boolean tryReEnableAccessibility() {
        if (!A11yToggle.setEnabled(this, false)) return false;
        new Handler(Looper.getMainLooper()).postDelayed(() -> A11yToggle.setEnabled(this, true), 700);
        L.i(this, "Đang tự bật lại Trợ năng");
        return true;
    }

    private void notifyAccessibilityBroken() {
        L.i(this, "Trợ năng đã bật nhưng bị hệ thống ngắt -> nhắc bật lại");
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                "warn", "Cảnh báo", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "warn")
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("Giữ ảnh / Sao chép đang không chạy")
                .setContentText("Hệ thống đã ngắt Trợ năng của IslandDrop. Bấm để tắt rồi bật lại.")
                .setStyle(new Notification.BigTextStyle().bigText(
                        "Hệ thống đã ngắt Trợ năng của IslandDrop (thường do dọn dẹp đa nhiệm). "
                                + "Bấm vào đây, TẮT rồi BẬT lại \"IslandDrop: giữ ảnh để gửi\"."))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        nm.notify(2, n);
    }

    private boolean addIsland() {
        island = new IslandView(this, this);
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                island.windowHeight(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = 0;
        lp.alpha = IDLE_ALPHA;
        lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setTitle("IslandDrop");
        try {
            wm.addView(island, lp);
            return true;
        } catch (RuntimeException ex) {
            L.i(this, "Không thêm được overlay: " + ex);
            island = null;
            return false;
        }
    }

    // ---------------------------------------------------------------- IslandView.Host

    @Override
    public List<ShareTargets.Target> targetsFor(ClipDescription d) {
        return targets.get(ShareTargets.keyFor(d));
    }

    @Override
    public void setInteractive(boolean on) {
        if (island == null || lp == null) return;
        if (on) {
            lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            lp.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH; // chạm ra ngoài -> thu khay
            lp.alpha = 1f;
        } else {
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            lp.flags &= ~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            lp.alpha = IDLE_ALPHA;
        }
        try {
            wm.updateViewLayout(island, lp);
        } catch (RuntimeException ex) {
            L.i(this, "updateViewLayout lỗi: " + ex);
        }
    }

    @Override
    public boolean onDropOnTarget(ShareTargets.Target t, DragEvent e) {
        L.i(this, "Thả vào " + t.component.flattenToShortString());
        try {
            // DragEvent bị tái sử dụng sau khi trả về, startActivity đóng gói nó ngay lập tức
            startActivity(new Intent(this, DropActivity.class)
                    .putExtra(DropActivity.EXTRA_EVENT, e)
                    .putExtra(DropActivity.EXTRA_TARGET, t.component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            ShareTargets.recordUse(this, t.component);
            return true;
        } catch (RuntimeException ex) {
            L.i(this, "Không mở được DropActivity: " + ex);
            return false;
        }
    }

    @Override
    public void onDragFinished() {
        targets.refreshAsync();
    }

    @Override
    public void onAddApps(boolean launcher) {
        try {
            startActivity(new Intent(this, AppPickerActivity.class)
                    .putExtra(AppPickerActivity.EXTRA_LAUNCHER, launcher)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ex) {
            L.i(this, "Không mở được màn hình chọn app: " + ex);
        }
    }

    // ---------------------------------------------------------------- đảo luôn hiện (kiểu Atoll)

    private final Handler main = new Handler(Looper.getMainLooper());
    private PillView pill;
    private WindowManager.LayoutParams pillLp;
    /** WindowManager + loại cửa sổ đang giữ viên đảo và bảng (Trợ năng hoặc lớp phủ thường). */
    private WindowManager pillWm;
    private int pillType;
    private PanelView panel;
    private long timerEnd;              // SystemClock.elapsedRealtime(); 0 = không hẹn giờ
    private long timerTotal;            // tổng thời gian hẹn (cho vòng tiến độ)
    private long chargeUntil, doneUntil, eventUntil;
    private String doneLabel = "Hết giờ", eventLabel = "";
    // Pomodoro (Atoll FocusTimer): 25 tập trung / 5 nghỉ / 15 nghỉ dài sau phiên 4
    private int pomoPhase = -1, pomoRound = 1;
    // bấm giờ
    private boolean swRunning;
    private long swStart, swAccum;
    /** Lúc chính app vừa chép chữ (bỏ qua thẻ "Đã sao chép" cho lần đó). */
    static volatile long selfCopyAt;
    private BroadcastReceiver powerReceiver;
    private static final long PANEL_IDLE_MS = 20_000;

    /** Trợ năng vừa kết nối / ngắt: dựng lại viên đảo bằng loại cửa sổ phù hợp. */
    void reattachPill() {
        main.post(() -> {
            if (instance != this) return;
            removePill();
            applyAlwaysIsland();
            updateNotification();   // nút trong thông báo theo trạng thái Trợ năng mới
        });
    }

    /** Nhạc đổi bài / phát / dừng (MediaListener gọi trên luồng chính). */
    void onMediaChanged() {
        Lyrics.track(MediaListener.current, IslandSettings.lyrics(this));
        updatePill();
        if (panel != null) panel.refresh();
    }

    /** Chọn nội dung viên đảo theo ưu tiên: sạc > hết giờ > nhắc nhở > hẹn giờ/Pomodoro > bấm giờ > nhạc > rảnh. */
    private void updatePill() {
        if (pill == null) return;
        long now = SystemClock.elapsedRealtime();
        MediaState m = MediaListener.current;
        int kind;
        String label = null;
        Bitmap art = null;
        boolean playing = false;
        float prog = -1f;
        boolean mediaPlaying = m != null && m.playing;
        // thông báo nhà xếp hàng: chờ hết hẹn giờ / bấm giờ; warn được CHEN lên nhạc đang phát (người dùng chọn),
        // info thì chờ cả nhạc
        if (now >= homeUntil && !homeQueue.isEmpty() && timerEnd == 0 && !swRunning) {
            boolean warn = (Integer) homeQueue.peekFirst()[0] == 1;
            if (warn || !mediaPlaying) startHome(homeQueue.removeFirst());
        }
        String emoji = null;
        Bitmap icon = null;
        boolean alarm = false;
        if (homeLevel == 2 && now < homeUntil) {          // BÁO ĐỘNG: đè lên tất cả, tới khi chạm tắt
            kind = PillView.K_EVENT;
            label = homeLabel;
            emoji = homeEmoji;
            alarm = true;
        } else if (callState == 1) {                      // cuộc gọi đến
            kind = PillView.K_EVENT;
            label = "Cuộc gọi đến";
            emoji = "📞";
        } else if (callState == 2) {                      // đang gọi: đếm giờ
            long e = now - callSince;
            kind = PillView.K_TIMER;
            label = "📞 " + PanelView.fmt(e - 999);
            prog = (e % 60_000) / 60_000f;
        } else if (now < chargeUntil) {
            kind = PillView.K_CHARGE;
            label = batteryPercent() + "%";
        } else if (now < doneUntil) {
            kind = PillView.K_TIMER;
            label = doneLabel;
            prog = 1f;
        } else if (now < eventUntil) {
            kind = PillView.K_EVENT;
            label = eventLabel;
            emoji = eventEmoji;                           // null = chuông nhắc nhở
        } else if (now < homeUntil) {                     // thông báo nhà info / warn
            kind = PillView.K_EVENT;
            label = homeLabel;
            emoji = homeEmoji;
        } else if (navLabel != null) {                    // dẫn đường Google Maps: mũi tên rẽ + khoảng cách
            kind = PillView.K_EVENT;
            label = navLabel;
            icon = navIcon;
            emoji = navIcon == null ? "🧭" : null;
        } else if (timerEnd > 0) {
            kind = PillView.K_TIMER;
            label = (pomoPhase == 0 ? "🍅 " : pomoPhase > 0 ? "☕ " : "") + PanelView.fmt(timerEnd - now);
            prog = timerTotal > 0 ? 1f - (timerEnd - now) / (float) timerTotal : 0f;
        } else if (swRunning) {
            long e = stopwatchElapsed();
            kind = PillView.K_TIMER;
            label = PanelView.fmt(e - 999);
            prog = (e % 60_000) / 60_000f;
        } else if (m != null) {
            kind = PillView.K_MEDIA;
            art = m.art;
            playing = m.playing;
        } else {
            kind = PillView.K_IDLE;
        }
        String track = m != null ? m.pkg + "|" + m.title : null;
        if (kind == PillView.K_EVENT) pill.setEventStyle(emoji, icon, alarm);
        pill.setState(kind, art, playing, label, prog, track);
    }

    // ---- sự kiện hệ thống (SysEvents: chuông, tai nghe, pin, đèn báo camera / micro)

    private SysEvents sysEvents;
    private String eventEmoji;
    private boolean privCam, privMic;

    private final SysEvents.Sink sysSink = new SysEvents.Sink() {
        @Override
        public void onSysEvent(String emoji, String label, long ms) {
            // không chen vào lúc đang hiện nhắc nhở / thông báo nhà
            long now = SystemClock.elapsedRealtime();
            if (now < eventUntil && eventEmoji == null) return;
            if (homeLevel >= 0 && now < homeUntil) return;
            eventEmoji = emoji;
            eventLabel = label;
            eventUntil = now + ms;
            updatePill();
            main.postDelayed(DropService.this::updatePill, ms + 50);
        }

        @Override
        public void onPrivacy(boolean camera, boolean mic) {
            privCam = camera;
            privMic = mic;
            if (pill != null) pill.setPrivacy(camera, mic);
        }

        @Override
        public void onIdleInfo(String text) {
            idleInfo = text;
            if (pill != null) pill.setIdleInfo(text);
        }
    };

    private String idleInfo = "";

    // ---- cuộc gọi, lịch hẹn (PhoneWatch), dẫn đường (MediaListener đọc riêng thông báo Google Maps)

    private PhoneWatch phoneWatch;
    private int callState;
    private long callSince;
    private String navLabel;
    private Bitmap navIcon;

    private final PhoneWatch.Sink phoneSink = new PhoneWatch.Sink() {
        @Override
        public void onCallState(int state) {
            if (state == 2 && callState != 2) callSince = SystemClock.elapsedRealtime();
            callState = state;
            main.removeCallbacks(callTick);
            if (state == 2) main.post(callTick);
            updatePill();
        }

        @Override
        public void onCalendar(String label) {
            sysSink.onSysEvent("📅", label, 8000);
        }
    };

    private final Runnable callTick = new Runnable() {
        @Override
        public void run() {
            if (callState != 2) return;
            updatePill();
            main.postDelayed(this, 1000);
        }
    };

    void applyCallWatch() {
        if (phoneWatch == null) phoneWatch = new PhoneWatch(this, phoneSink);
        phoneWatch.applyCalls();
    }

    void applyCalendar() {
        if (phoneWatch == null) phoneWatch = new PhoneWatch(this, phoneSink);
        phoneWatch.applyCalendar();
    }

    /** MediaListener: thông báo dẫn đường của Google Maps (null = hết dẫn đường). */
    void onNavigation(String label, Bitmap icon) {
        main.post(() -> {
            navLabel = label;
            navIcon = icon;
            updatePill();
        });
    }

    /** Công tắc tính năng trong app vừa đổi: áp dụng ngay (không cần khởi động lại). */
    void applyFeatures() {
        if (sysEvents != null) sysEvents.poke();
        if (!SysEvents.on(this, "ev_maps")) {   // tắt dẫn đường: bỏ ngay mũi tên đang hiện
            navLabel = null;
            navIcon = null;
        }
        applyCallWatch();
        applyCalendar();
        updatePill();
    }

    // ---- thông báo nhà thông minh (HomeLink, MQTT hg/notify)

    private HomeLink homeLink;
    private final java.util.ArrayDeque<Object[]> homeQueue = new java.util.ArrayDeque<>();
    private long homeUntil;
    private int homeLevel = -1;
    private String homeLabel = "", homeEmoji;

    /** Bật / tắt / kết nối lại theo cài đặt (gọi khi khởi động và khi người dùng lưu tài khoản). */
    void applyHomeLink() {
        if (homeLink == null) homeLink = new HomeLink(this, this::onHomeEvent);
        homeLink.apply();
    }

    private static String homeIcon(String cat) {
        switch (cat == null ? "" : cat) {
            case "offline": return "📡";
            case "online": return "✅";
            case "hot": return "🌡️";
            case "error": return "⚠️";
            case "ota": return "⬆️";
            case "light": return "💡";
            case "motion": return "🚶";
            case "door": return "🚪";
            case "bell": return "🔔";
            case "smoke": return "🔥";
            case "leak": return "💧";
            default: return "🏠";
        }
    }

    /**
     * Đặc tả thong-bao-dao.md: info 4 s không rung, xếp hàng sau nhạc / hẹn giờ; warn 10 s + rung 1 nhịp, chen lên
     * nhạc đang phát (người dùng chọn 03/12) nhưng chờ hẹn giờ / bấm giờ.
     * alarm: đè lên nhạc / hẹn giờ, rung mạnh lặp lại tới khi chạm tắt (tối đa 60 s), xong trả lại như cũ.
     */
    void onHomeEvent(int level, String cat, String title, String text) {
        String label = title.isEmpty() ? text : text.isEmpty() ? title : title + ": " + text;
        Object[] ev = {level, homeIcon(cat), label};
        L.i(this, "Thông báo nhà: mức " + level + ", loại " + cat);   // không ghi nội dung
        if (level == 2) {
            startHome(ev);
        } else {
            if (level == 1) vibrate(new long[]{0, 120}, -1);   // warn: rung ngay để biết, kể cả khi phải chờ hiện
            while (homeQueue.size() >= 5) homeQueue.removeFirst();
            homeQueue.addLast(ev);
        }
        updatePill();
    }

    private void startHome(Object[] ev) {
        homeLevel = (Integer) ev[0];
        homeEmoji = (String) ev[1];
        homeLabel = (String) ev[2];
        long dur = homeLevel == 2 ? 60_000 : homeLevel == 1 ? 10_000 : 4_000;
        homeUntil = SystemClock.elapsedRealtime() + dur;
        main.removeCallbacks(homeEnd);
        main.postDelayed(homeEnd, dur + 50);
        if (homeLevel == 2) vibrate(new long[]{0, 600, 300, 600, 300}, 0);   // lặp tới khi tắt
    }

    private final Runnable homeEnd = this::dismissHome;

    /** Hết giờ hoặc người dùng chạm tắt báo động: trả lại nhạc / hẹn giờ, hiện tin kế trong hàng. */
    void dismissHome() {
        main.removeCallbacks(homeEnd);
        if (homeLevel == 2) cancelVibrate();
        homeUntil = 0;
        homeLevel = -1;
        updatePill();   // tự lấy tin kế tiếp nếu được
    }

    private void vibrate(long[] pattern, int repeat) {
        try {
            android.os.Vibrator v = getSystemService(android.os.Vibrator.class);
            if (v != null) v.vibrate(android.os.VibrationEffect.createWaveform(pattern, repeat));
        } catch (RuntimeException ignored) {
            // máy không rung
        }
    }

    private void cancelVibrate() {
        try {
            android.os.Vibrator v = getSystemService(android.os.Vibrator.class);
            if (v != null) v.cancel();
        } catch (RuntimeException ignored) {
            // bỏ qua
        }
    }

    /** Cửa sổ cảm ứng luôn vừa khít bề ngang viên thuốc (cửa sổ vẽ thì không nhận chạm). */
    private void setTouchWidth(int px) {
        if (pillTouch == null || touchLp == null || touchLp.width == px) return;
        touchLp.width = px;
        try {
            pillWm.updateViewLayout(pillTouch, touchLp);
        } catch (RuntimeException ex) {
            L.i(this, "Đổi cỡ vùng chạm đảo lỗi: " + ex);
        }
    }

    private final PillView.Listener pillListener = new PillView.Listener() {
        @Override
        public void onTap() {
            pill.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            if (homeLevel >= 0 && SystemClock.elapsedRealtime() < homeUntil) {   // chạm = tắt thông báo nhà / báo động
                dismissHome();
                return;
            }
            if (callState != 0) {                          // đang gọi / đổ chuông: chạm = về màn hình cuộc gọi
                try {
                    getSystemService(android.telecom.TelecomManager.class).showInCallScreen(false);
                    return;
                } catch (SecurityException ignored) {
                    // không có quyền: mở bảng như thường
                }
            }
            if (navLabel != null && panel == null) {       // đang dẫn đường: chạm = mở Google Maps
                Intent i = getPackageManager().getLaunchIntentForPackage(MediaListener.MAPS);
                if (i != null) {
                    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
            }
            if (panel != null) closePanel();
            else openPanel();
        }

        @Override
        public void onSwipeDown() {
            if (panel == null) {
                pill.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
                openPanel();
            }
        }

        @Override
        public void onSwipeHorizontal(int dir) {
            if (MediaListener.current == null) return;
            pill.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            panelHost.mediaSkip(dir);
        }

        @Override
        public void onPillWidth(int px) {
            setTouchWidth(px);
        }

        @Override
        public void onOpenMedia() {
            pill.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            openMediaApp();
        }
    };

    /** Mở app đang phát nhạc: màn hình phát mà app khai báo (MediaSession), không có thì mở app. */
    void openMediaApp() {
        MediaState m = MediaListener.current;
        if (m == null) return;
        try {
            PendingIntent pi = m.controller.getSessionActivity();
            if (pi != null) {
                android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
                if (Build.VERSION.SDK_INT >= 34) {
                    o.setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                }
                pi.send(this, 0, null, null, null, null, o.toBundle());
                return;
            }
        } catch (Exception ex) {
            L.i(this, "Mở màn hình phát lỗi, mở app: " + ex);
        }
        Intent i = getPackageManager().getLaunchIntentForPackage(m.pkg);
        if (i != null) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ex) {
                L.i(this, "Không mở được app nhạc: " + ex);
            }
        }
    }

    // ---- bảng mở rộng

    private final Runnable panelRefresh = new Runnable() {
        @Override
        public void run() {
            if (panel == null) return;
            panel.refresh();
            main.postDelayed(this, 500);
        }
    };
    private final Runnable panelIdle = this::closePanel;

    private WindowManager.LayoutParams panelLp;

    private void openPanel() {
        if (panel != null || pillWm == null || pill == null) return;
        MediaState m = MediaListener.current;
        int start = m != null && m.playing ? PanelView.P_MUSIC
                : timerEnd > 0 || swRunning ? PanelView.P_TIMER : PanelView.lastPage;
        PanelView v = new PanelView(this, panelHost, start);
        float dp = getResources().getDisplayMetrics().density;
        Rect screen = wm.getMaximumWindowMetrics().getBounds();
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                screen.width() - (int) (20 * dp), WindowManager.LayoutParams.WRAP_CONTENT,
                pillType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        panelLp = p;
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = (int) (4 * dp);
        p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        p.setTitle("IslandDrop-panel");
        try {
            pillWm.addView(v, p);
        } catch (RuntimeException ex) {
            L.i(this, "Không mở được bảng đảo: " + ex);
            return;
        }
        panel = v;
        v.animateOpen(pill.pillWidth(), PillView.pillHeightPx(this));
        // viên đảo bị bảng che hết: thôi vẽ (đỡ GPU lúc chuyển trang), hiện lại khi bảng thu về
        pill.postDelayed(() -> {
            if (panel == v && pill != null) pill.setVisibility(View.INVISIBLE);
        }, 300);
        main.removeCallbacks(panelRefresh);
        main.postDelayed(panelRefresh, 500);
        resetPanelIdle();
    }

    private void resetPanelIdle() {
        main.removeCallbacks(panelIdle);
        if (panel != null && panel.typing()) return;   // đang gõ: không tự đóng
        // đang xem lời bài hát / bấm giờ: để lâu hơn
        long ms = panel != null && (panel.page() == PanelView.P_MUSIC || panel.page() == PanelView.P_TIMER) ? 45_000 : PANEL_IDLE_MS;
        main.postDelayed(panelIdle, ms);
    }

    private void closePanel() {
        if (panel == null) return;
        PanelView v = panel;
        panel = null;
        main.removeCallbacks(panelRefresh);
        main.removeCallbacks(panelIdle);
        WindowManager w = pillWm;
        if (pill != null) pill.setVisibility(View.VISIBLE);
        v.animateClose(pill != null ? pill.pillWidth() : 300, PillView.pillHeightPx(this), () -> {
            try {
                if (w != null) w.removeViewImmediate(v);
            } catch (RuntimeException ignored) {
                // đã gỡ
            }
            if (pill != null) pill.playEnter();   // MorphIn: viên thuốc hiện lại mềm như Atoll
        });
    }

    private void closePanelNow() {
        if (panel == null) return;
        main.removeCallbacks(panelRefresh);
        main.removeCallbacks(panelIdle);
        if (pill != null) pill.setVisibility(View.VISIBLE);
        try {
            if (pillWm != null) pillWm.removeViewImmediate(panel);
        } catch (RuntimeException ignored) {
            // đã gỡ
        }
        panel = null;
    }

    private final PanelView.Host panelHost = new PanelView.Host() {
        @Override
        public MediaState media() {
            return MediaListener.current;
        }

        @Override
        public void mediaPlayPause() {
            MediaState m = MediaListener.current;
            if (m == null) return;
            try {
                if (m.playing) m.controller.getTransportControls().pause();
                else m.controller.getTransportControls().play();
            } catch (RuntimeException ex) {
                L.i(DropService.this, "Điều khiển nhạc lỗi: " + ex);
            }
        }

        @Override
        public void mediaSkip(int dir) {
            MediaState m = MediaListener.current;
            if (m == null) return;
            try {
                if (dir > 0) m.controller.getTransportControls().skipToNext();
                else m.controller.getTransportControls().skipToPrevious();
            } catch (RuntimeException ex) {
                L.i(DropService.this, "Chuyển bài lỗi: " + ex);
            }
        }

        @Override
        public void mediaSeek(long ms) {
            MediaState m = MediaListener.current;
            if (m == null) return;
            try {
                m.controller.getTransportControls().seekTo(ms);
            } catch (RuntimeException ex) {
                L.i(DropService.this, "Tua nhạc lỗi: " + ex);
            }
        }

        @Override
        public void openMediaApp() {
            closePanel();
            DropService.this.openMediaApp();
        }

        @Override
        public boolean hasMediaAccess() {
            String s = android.provider.Settings.Secure.getString(getContentResolver(),
                    "enabled_notification_listeners");
            return s != null && s.contains(getPackageName() + "/");
        }

        @Override
        public void openMediaAccessSettings() {
            closePanel();
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ex) {
                L.i(DropService.this, "Không mở được cài đặt Truy cập thông báo: " + ex);
            }
        }

        @Override
        public List<ShareTargets.Target> quickApps() {
            return QuickApps.targets(DropService.this);
        }

        @Override
        public void launch(ShareTargets.Target t) {
            closePanel();
            QuickApps.launch(DropService.this, t.component);
        }

        @Override
        public void addQuickApps() {
            closePanel();
            onAddApps(true);
        }

        @Override
        public long timerRemaining() {
            return timerEnd > 0 ? Math.max(0, timerEnd - SystemClock.elapsedRealtime()) : 0;
        }

        @Override
        public long timerTotal() {
            return timerTotal;
        }

        @Override
        public void startTimer(long ms) {
            pomoPhase = -1;
            runTimer(ms);
            L.i(DropService.this, "Hẹn giờ " + ms / 60000 + " phút");
        }

        @Override
        public int pomoPhase() {
            return pomoPhase;
        }

        @Override
        public int pomoRound() {
            return pomoRound;
        }

        @Override
        public void startPomodoro() {
            pomoPhase = 0;
            pomoRound = 1;
            runTimer(POMO_MS[0]);
            L.i(DropService.this, "Pomodoro: bắt đầu");
        }

        @Override
        public void skipPomodoro() {
            if (pomoPhase < 0) return;
            nextPomoPhase();
        }

        @Override
        public long stopwatchElapsed() {
            return DropService.this.stopwatchElapsed();
        }

        @Override
        public boolean stopwatchRunning() {
            return swRunning;
        }

        @Override
        public void stopwatchToggle() {
            long now = SystemClock.elapsedRealtime();
            if (swRunning) {
                swAccum += now - swStart;
                swRunning = false;
            } else {
                swStart = now;
                swRunning = true;
                main.removeCallbacks(swTick);
                main.post(swTick);
            }
            updatePill();
        }

        @Override
        public void stopwatchReset() {
            swRunning = false;
            swAccum = 0;
            main.removeCallbacks(swTick);
            updatePill();
        }

        @Override
        public void copyText(String s) {
            selfCopyAt = SystemClock.elapsedRealtime();
            try {
                android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("IslandDrop", s));
            } catch (RuntimeException ex) {
                L.i(DropService.this, "Chép chữ lỗi: " + ex);
            }
        }

        @Override
        public void setPanelFocusable(boolean on) {
            if (panel == null || panelLp == null || pillWm == null) return;
            if (on) {
                panelLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                main.removeCallbacks(panelIdle);
            } else {
                panelLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                resetPanelIdle();
            }
            try {
                pillWm.updateViewLayout(panel, panelLp);
            } catch (RuntimeException ex) {
                L.i(DropService.this, "Đổi chế độ bàn phím của bảng lỗi: " + ex);
            }
        }

        @Override
        public void addTimer(long ms) {
            if (timerEnd > 0) {
                timerEnd += ms;
                timerTotal += ms;
            }
            updatePill();
            if (panel != null) panel.refresh();
        }

        @Override
        public void cancelTimer() {
            timerEnd = 0;
            pomoPhase = -1;
            main.removeCallbacks(timerTick);
            updatePill();
            if (panel != null) panel.refresh();
        }

        @Override
        public void closePanel() {
            DropService.this.closePanel();
        }

        @Override
        public void touched() {
            resetPanelIdle();
        }

        @Override
        public void pauseAccessibility() {
            closePanel();
            DropService.this.pauseAccessibility();
        }
    };

    // ---- hẹn giờ

    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            if (timerEnd == 0) return;
            long rem = timerEnd - SystemClock.elapsedRealtime();
            if (rem <= 0) {
                timerEnd = 0;
                timerDone();
                return;
            }
            updatePill();
            main.postDelayed(this, Math.max(50, rem % 1000 + 5));   // khớp nhịp từng giây
        }
    };

    private static final long[] POMO_MS = {25 * 60_000L, 5 * 60_000L, 15 * 60_000L};

    private void runTimer(long ms) {
        timerEnd = SystemClock.elapsedRealtime() + ms;
        timerTotal = ms;
        doneUntil = 0;
        main.removeCallbacks(timerTick);
        main.post(timerTick);
        updatePill();
        if (panel != null) panel.refresh();
    }

    /** Sang phiên Pomodoro kế: tập trung → nghỉ ngắn (phiên 1–3) / nghỉ dài (phiên 4) → tập trung. */
    private void nextPomoPhase() {
        if (pomoPhase == 0) {
            pomoPhase = pomoRound >= 4 ? 2 : 1;
        } else {
            pomoRound = pomoPhase == 2 ? 1 : pomoRound + 1;
            pomoPhase = 0;
        }
        runTimer(POMO_MS[pomoPhase]);
    }

    long stopwatchElapsed() {
        return swAccum + (swRunning ? SystemClock.elapsedRealtime() - swStart : 0);
    }

    private final Runnable swTick = new Runnable() {
        @Override
        public void run() {
            if (!swRunning) return;
            updatePill();
            main.postDelayed(this, 1000 - stopwatchElapsed() % 1000 + 5);
        }
    };

    /** Tới giờ nhắc nhở (ReminderReceiver gọi): đảo hiện chuông + tên việc 10 giây. */
    void showEvent(String text) {
        main.post(() -> {
            eventEmoji = null;
            eventLabel = text;
            eventUntil = SystemClock.elapsedRealtime() + 10_000;
            updatePill();
            main.postDelayed(this::updatePill, 10_100);
            if (pill != null) pill.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
        });
    }

    private void timerDone() {
        L.i(this, "Hết giờ");
        int ph = pomoPhase;
        doneLabel = ph == 0 ? "Nghỉ thôi!" : ph > 0 ? "Tập trung!" : "Hết giờ";
        doneUntil = SystemClock.elapsedRealtime() + 6000;
        if (ph >= 0) {
            // Pomodoro: tự sang phiên kế (hiện "Nghỉ thôi!" 6 s rồi đếm tiếp)
            main.postDelayed(() -> {
                if (pomoPhase == ph && timerEnd == 0) nextPomoPhase();
            }, 6000);
        }
        updatePill();
        main.postDelayed(this::updatePill, 6100);
        if (panel != null) panel.refresh();
        try {
            android.os.Vibrator vib = getSystemService(android.os.Vibrator.class);
            if (vib != null) {
                vib.vibrate(android.os.VibrationEffect.createWaveform(new long[]{0, 350, 180, 350, 180, 600}, -1));
            }
        } catch (RuntimeException ignored) {
            // máy không rung
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                "timer", "Hẹn giờ trên đảo", NotificationManager.IMPORTANCE_HIGH));
        nm.notify(3, new Notification.Builder(this, "timer")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(ph < 0 ? "Hết giờ!" : doneLabel)
                .setContentText(ph == 0 ? "Xong phiên tập trung " + pomoRound + "/4 — nghỉ " + (pomoRound >= 4 ? 15 : 5) + " phút"
                        : ph > 0 ? "Hết giờ nghỉ — vào phiên tập trung mới" : "Hẹn giờ trên đảo đã kết thúc")
                .setAutoCancel(true)
                .build());
    }

    // ---- sạc pin

    private int batteryPercent() {
        android.os.BatteryManager bm = getSystemService(android.os.BatteryManager.class);
        return bm == null ? 0 : bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }

    private void registerPower() {
        if (powerReceiver != null) return;
        powerReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (!Intent.ACTION_POWER_CONNECTED.equals(i.getAction())) return;
                chargeUntil = SystemClock.elapsedRealtime() + 3500;
                updatePill();
                main.postDelayed(DropService.this::updatePill, 3600);
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(powerReceiver, f);
    }

    private void unregisterPower() {
        if (powerReceiver == null) return;
        try {
            unregisterReceiver(powerReceiver);
        } catch (RuntimeException ignored) {
            // chưa đăng ký
        }
        powerReceiver = null;
    }

    /** Bật/tắt viên đảo luôn hiện theo cài đặt (ẩn khi xoay ngang để không che phim/game). */
    void applyAlwaysIsland() {
        boolean portrait = getResources().getConfiguration().orientation
                != android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        boolean want = MainActivity.isAlwaysIsland(this) && portrait;
        if (want && pill == null) addPill();
        else if (!want && pill != null) removePill();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        applyAlwaysIsland();
    }

    private View pillTouch;
    private WindowManager.LayoutParams touchLp;

    private WindowManager.LayoutParams overlayLp(int w, int h, int type, int flags, String title) {
        float dp = getResources().getDisplayMetrics().density;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h, type,
                flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = (int) (4 * dp);
        p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        p.setTitle(title);
        return p;
    }

    /**
     * Hai cửa sổ: (1) cửa sổ VẼ rộng (viên thuốc + bóng + aura), KHÔNG nhận chạm;
     * (2) cửa sổ CẢM ỨNG trong suốt, vừa khít viên thuốc — để bóng/aura không chặn kéo thanh thông báo.
     */
    private void addPill() {
        PillView v = new PillView(this, pillListener);
        v.setCharacter(MainActivity.character(this));
        // Có Trợ năng: lớp phủ Trợ năng, nằm TRÊN thanh trạng thái nên chạm vào camera luôn trúng.
        // Không có: lớp phủ thường (dưới thanh trạng thái HiOS; phải mờ <= 0.8 để chạm xuyên qua phần bóng).
        ViewerWatcher a11y = ViewerWatcher.instance;
        WindowManager targetWm = a11y != null ? a11y.getSystemService(WindowManager.class) : wm;
        int type = a11y != null ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        WindowManager.LayoutParams p = overlayLp(PillView.windowWidthPx(this), PillView.windowHeightPx(this),
                type, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, "IslandDrop-pill");
        if (a11y == null) p.alpha = IDLE_ALPHA;

        View touch = new View(this) {
            @Override
            public boolean onTouchEvent(MotionEvent e) {
                PillView pv = pill;
                if (pv == null) return false;
                float offset = (pv.getWidth() - getWidth()) / 2f;
                return pv.handleTouch(e, offset);
            }
        };
        WindowManager.LayoutParams tp = overlayLp((int) v.pillWidth(), PillView.pillHeightPx(this),
                type, 0, "IslandDrop-pill-touch");
        try {
            targetWm.addView(v, p);
            targetWm.addView(touch, tp);
            pill = v;
            pillLp = p;
            pillTouch = touch;
            touchLp = tp;
            pillWm = targetWm;
            pillType = type;
            registerPower();
            updatePill();
            v.setPrivacy(privCam, privMic);
            v.setIdleInfo(idleInfo);
            L.i(this, "Đảo luôn hiện: bật (" + (a11y != null ? "lớp phủ Trợ năng" : "lớp phủ thường") + ")");
        } catch (RuntimeException ex) {
            L.i(this, "Không hiện được đảo luôn hiện: " + ex);
            try {
                targetWm.removeViewImmediate(v);
            } catch (RuntimeException ignored) {
                // chưa thêm
            }
        }
    }

    private void removePill() {
        if (pill == null) return;
        closePanelNow();
        unregisterPower();
        for (View v : new View[]{pillTouch, pill}) {
            if (v == null) continue;
            try {
                pillWm.removeViewImmediate(v);
            } catch (RuntimeException ignored) {
                // đã gỡ (vd dịch vụ Trợ năng đã chết kéo theo cửa sổ)
            }
        }
        pill = null;
        pillLp = null;
        pillTouch = null;
        touchLp = null;
        pillWm = null;
        L.i(this, "Đảo luôn hiện: tắt");
    }

    /** Cài đặt giao diện đổi: áp dụng ngay lên viên đảo. */
    void applySettings() {
        Lyrics.track(MediaListener.current, IslandSettings.lyrics(this));
        if (pill != null) pill.applySettings();
    }

    /** Đổi nhân vật (từ màn hình chọn nhân vật). */
    void applyCharacter() {
        if (pill != null) pill.setCharacter(MainActivity.character(this));
    }

    /** Gọi sau khi người dùng đổi ghim/ẩn app. */
    void refreshTargets() {
        targets.invalidate();
    }

    // ---------------------------------------------------------------- giữ ảnh đang xem

    /** Viên thông báo ngắn trên đảo (gọi trên luồng chính). */
    void showStatus(String text, long autoHideMs) {
        if (island != null) island.showStatus(text, autoHideMs);
    }

    private FlyView fly;

    /**
     * Mở khay chạm để gửi ảnh đang xem (gọi trên luồng chính).
     * Nếu có ảnh thu nhỏ: chạy hiệu ứng ảnh bay từ màn hình lên đảo trước, khay giãn ra khi ảnh tới nơi.
     */
    void showViewerShare(Uri image, Bitmap thumb) {
        if (island == null) return;
        Runnable openTray = () -> {
            if (island != null) island.showTap(targets.get("image/*"), image);
        };
        if (thumb == null || thumb.getWidth() == 0 || thumb.getHeight() == 0) {
            openTray.run();
            return;
        }
        removeFly();
        Rect screen = wm.getMaximumWindowMetrics().getBounds();
        float sw = screen.width(), sh = screen.height();
        // ảnh đang hiện "vừa màn hình" (fit-center) trong Thư viện
        float s = Math.min(sw / thumb.getWidth(), sh / thumb.getHeight());
        float w = thumb.getWidth() * s, h = thumb.getHeight() * s;
        RectF from = new RectF((sw - w) / 2f, (sh - h) / 2f, (sw + w) / 2f, (sh + h) / 2f);
        float dp = getResources().getDisplayMetrics().density;
        RectF to = new RectF(sw / 2f - 100 * dp, 4 * dp, sw / 2f + 100 * dp, 38 * dp);

        FlyView v = new FlyView(this, thumb, from, to);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.alpha = IDLE_ALPHA;   // <= 0.8: chạm luôn xuyên qua, không làm Thư viện mất thao tác
        p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        p.setTitle("IslandDrop-fly");
        try {
            wm.addView(v, p);
        } catch (RuntimeException ex) {
            L.i(this, "Không chạy được hiệu ứng bay: " + ex);
            openTray.run();
            return;
        }
        fly = v;
        v.start(new FlyView.Listener() {
            @Override
            public void onArriving() {
                openTray.run();
            }

            @Override
            public void onFinished() {
                removeFly();
                thumb.recycle();
            }
        });
    }

    private void removeFly() {
        if (fly == null) return;
        FlyView v = fly;
        fly = null;
        try {
            wm.removeViewImmediate(v);
        } catch (RuntimeException ignored) {
            // đã gỡ
        }
    }

    /** Hiện thẻ "Đã sao chép" để gửi văn bản (gọi trên luồng chính). */
    void showClipText(String text) {
        if (island == null || text == null || text.isEmpty()) return;
        island.showClip(targets.get("text/plain"), text);
    }

    @Override
    public void onTapTarget(ShareTargets.Target t, Uri src, String text) {
        L.i(this, "Chạm gửi tới " + t.component.flattenToShortString());
        ShareTargets.recordUse(this, t.component);
        final Context app = getApplicationContext();
        if (src == null) {
            // văn bản: gửi thẳng, không cần chép tệp
            Sharer.launch(app, t.component, new ArrayList<>(), new ArrayList<>(), text);
            return;
        }
        new Thread(() -> {
            ArrayList<Uri> uris = new ArrayList<>();
            ArrayList<String> mimes = new ArrayList<>();
            try {
                File f = Sharer.copy(app, src, Sharer.prepareDir(app), 0, "image/jpeg");
                uris.add(ShareProvider.uriFor(app, f));
                mimes.add(ShareProvider.mimeOf(f.getName()));
            } catch (Exception ex) {
                L.i(app, "Không chép được ảnh đang xem: " + ex);
            }
            new Handler(Looper.getMainLooper()).post(
                    () -> Sharer.launch(app, t.component, uris, mimes, null));
        }, "IslandDrop-tap").start();
    }
}
