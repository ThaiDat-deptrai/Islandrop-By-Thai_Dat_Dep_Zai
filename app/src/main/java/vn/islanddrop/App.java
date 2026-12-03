package vn.islanddrop;

import android.app.Application;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Ghi lại nguyên nhân crash vào files/crash.txt (logcat của HiOS xoay vòng rất nhanh nên hay mất).
 * Đọc: adb shell run-as vn.islanddrop cat files/crash.txt. Chỉ ghi stack trace, không ghi dữ liệu người dùng.
 */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                File f = new File(getFilesDir(), "crash.txt");
                if (f.length() > 128 * 1024) f.delete();
                try (PrintWriter w = new PrintWriter(new FileWriter(f, true))) {
                    w.println("==== " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                            + " · luồng " + t.getName());
                    e.printStackTrace(w);
                }
            } catch (Throwable ignored) {
                // không để việc ghi log gây thêm lỗi
            }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }
}
