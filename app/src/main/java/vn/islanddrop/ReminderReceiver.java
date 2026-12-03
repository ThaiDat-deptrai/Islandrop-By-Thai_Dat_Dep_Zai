package vn.islanddrop;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Tới giờ nhắc: thông báo + rung, viên đảo hiện tên việc. Cũng đặt lại báo thức sau khi khởi động máy. */
public class ReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            Store.rescheduleAll(c);
            return;
        }
        String text = i.getStringExtra("text");
        if (text == null || text.isEmpty()) text = "Nhắc nhở";
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("reminder", "Nhắc nhở trên đảo",
                NotificationManager.IMPORTANCE_HIGH));
        nm.notify((int) i.getLongExtra("id", 4), new Notification.Builder(c, "reminder")
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(text)
                .setContentText("Nhắc nhở từ IslandDrop")
                .setAutoCancel(true)
                .build());
        try {
            android.os.Vibrator v = c.getSystemService(android.os.Vibrator.class);
            if (v != null) v.vibrate(android.os.VibrationEffect.createWaveform(new long[]{0, 220, 120, 220}, -1));
        } catch (RuntimeException ignored) {
            // máy không rung
        }
        DropService svc = DropService.instance;
        if (svc != null) svc.showEvent(text);
    }
}
