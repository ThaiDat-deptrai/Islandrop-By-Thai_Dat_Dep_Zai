package vn.islanddrop;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;

import java.util.HashSet;
import java.util.Set;

/**
 * Cuộc gọi và lịch hẹn lên đảo (tính năng thông minh, mặc định TẮT; bật trong Dynamic → Thông báo trên đảo):
 *  - cuộc gọi: đổ chuông / đang gọi (đếm giờ) — cần quyền trạng thái điện thoại, KHÔNG đọc số gọi đến;
 *  - lịch: cuộc hẹn sắp tới (còn 15 phút, 5 phút, bắt đầu) từ ứng dụng Lịch — cần quyền đọc lịch, chỉ đọc tiêu đề + giờ.
 */
final class PhoneWatch {

    interface Sink {
        /** 0 rảnh, 1 đổ chuông, 2 đang gọi. */
        void onCallState(int state);

        void onCalendar(String label);
    }

    private final Context ctx;
    private final Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TelephonyCallback callCb;

    PhoneWatch(Context c, Sink sink) {
        ctx = c.getApplicationContext();
        this.sink = sink;
    }

    private boolean granted(String perm) {
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    // ---------------------------------------------------------------- cuộc gọi

    void applyCalls() {
        boolean want = SysEvents.on(ctx, "ev_call") && granted(Manifest.permission.READ_PHONE_STATE);
        TelephonyManager tm = ctx.getSystemService(TelephonyManager.class);
        if (want && callCb == null && tm != null) {
            final class Cb extends TelephonyCallback implements TelephonyCallback.CallStateListener {
                @Override
                public void onCallStateChanged(int s) {
                    sink.onCallState(s == TelephonyManager.CALL_STATE_RINGING ? 1 : s == TelephonyManager.CALL_STATE_OFFHOOK ? 2 : 0);
                }
            }
            callCb = new Cb();
            try {
                tm.registerTelephonyCallback(ctx.getMainExecutor(), callCb);
            } catch (SecurityException e) {
                callCb = null;
            }
        } else if (!want && callCb != null) {
            try {
                if (tm != null) tm.unregisterTelephonyCallback(callCb);
            } catch (RuntimeException ignored) {
                // đã gỡ
            }
            callCb = null;
            sink.onCallState(0);
        }
    }

    // ---------------------------------------------------------------- lịch hẹn

    private final Set<String> notified = new HashSet<>();
    private boolean calRunning;

    private final Runnable calTick = new Runnable() {
        @Override
        public void run() {
            if (!calRunning) return;
            checkCalendar();
            main.postDelayed(this, 60_000);   // mỗi phút (truy vấn rất nhẹ)
        }
    };

    void applyCalendar() {
        boolean want = SysEvents.on(ctx, "ev_calendar") && granted(Manifest.permission.READ_CALENDAR);
        if (want && !calRunning) {
            calRunning = true;
            main.post(calTick);
        } else if (!want) {
            calRunning = false;
            main.removeCallbacks(calTick);
        }
    }

    /** Cuộc hẹn (không cả ngày) trong 16 phút tới: báo ở mốc 15 phút, 5 phút và lúc bắt đầu, mỗi mốc 1 lần. */
    private void checkCalendar() {
        long now = System.currentTimeMillis();
        Uri.Builder b = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(b, now - 60_000);
        ContentUris.appendId(b, now + 16 * 60_000L);
        String[] proj = {CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY};
        try (Cursor c = ctx.getContentResolver().query(b.build(), proj, CalendarContract.Instances.ALL_DAY + "=0",
                null, CalendarContract.Instances.BEGIN + " ASC")) {
            if (c == null) return;
            while (c.moveToNext()) {
                long id = c.getLong(0), begin = c.getLong(2);
                String title = c.getString(1);
                if (title == null || title.trim().isEmpty()) title = "Cuộc hẹn";
                long min = (begin - now + 30_000) / 60_000;          // làm tròn phút
                String stage = min <= 0 ? "0" : min <= 5 ? "5" : min <= 15 ? "15" : null;
                if (stage == null) continue;
                String key = id + "@" + begin + "#" + stage;
                if (!notified.add(key)) continue;
                sink.onCalendar(title.trim() + (min <= 0 ? " · bắt đầu" : " · còn " + min + " phút"));
                break;                                               // mỗi phút báo 1 cuộc hẹn
            }
            if (notified.size() > 200) notified.clear();
        } catch (SecurityException | IllegalArgumentException e) {
            L.i(ctx, "Lịch: không đọc được (" + e.getClass().getSimpleName() + ")");
        }
    }

    void stop() {
        calRunning = false;
        main.removeCallbacks(calTick);
        if (callCb != null) {
            try {
                ctx.getSystemService(TelephonyManager.class).unregisterTelephonyCallback(callCb);
            } catch (RuntimeException ignored) {
                // đã gỡ
            }
            callCb = null;
        }
    }
}
