package vn.islanddrop;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Cài đặt hiển thị của đảo (theo trang Appearance của Atoll). Đọc nhanh từ SharedPreferences;
 * đổi xong gọi {@link #changed(Context)} để đảo đang chạy áp dụng ngay.
 */
final class IslandSettings {

    private IslandSettings() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    // Giao diện
    static String theme(Context c) { return p(c).getString("theme", "default"); }
    static String aura(Context c) { return p(c).getString("aura", "aurora"); }
    static boolean shadow(Context c) { return p(c).getBoolean("shadow", true); }
    /** Độ rộng thêm/bớt (dp), -40..+60. Mặc định -16 cho gọn trên điện thoại. */
    static int widthExtra(Context c) { return p(c).getInt("width_extra", -16); }

    // Hoạt ảnh
    static boolean bouncy(Context c) { return p(c).getBoolean("bouncy", true); }
    static boolean fast(Context c) { return p(c).getBoolean("fast", false); }
    static boolean reactive(Context c) { return p(c).getBoolean("reactive", true); }
    static boolean liquidWaves(Context c) { return p(c).getBoolean("liquid_waves", false); }
    static boolean musicWaves(Context c) { return p(c).getBoolean("music_waves", true); }
    /** Độ mạnh sóng 0..100 (Atoll LiquidStrength, mặc định 60). */
    static int waveStrength(Context c) { return p(c).getInt("wave_strength", 60); }

    /** Hiệu năng: 0 tiết kiệm pin, 1 cân bằng (mặc định), 2 mượt nhất. */
    static int power(Context c) { return p(c).getInt("power", 1); }

    // Nhạc
    /** Tìm lời bài hát (LRCLIB, cần Internet; chỉ gửi tên bài + ca sĩ). */
    static boolean lyrics(Context c) { return p(c).getBoolean("lyrics", true); }
    /** Hiện dòng karaoke ngay trên viên đảo (đảo cao thêm một dòng). */
    static boolean lyricsPill(Context c) { return p(c).getBoolean("lyrics_pill", true); }

    static void put(Context c, String key, Object v) {
        SharedPreferences.Editor e = p(c).edit();
        if (v instanceof Boolean) e.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) e.putInt(key, (Integer) v);
        else e.putString(key, String.valueOf(v));
        e.apply();
        markSynced(c, key);
        changed(c);
    }

    /** Cài đặt dùng chung với Atoll (GitSync.SYNC_KEYS): ghi thời điểm sửa để gộp, hẹn đồng bộ. */
    static void markSynced(Context c, String key) {
        for (String k : GitSync.SYNC_KEYS) {
            if (k.equals(key)) {
                p(c).edit().putLong("upd_" + key, System.currentTimeMillis()).apply();
                GitSync.changed(c);
                return;
            }
        }
    }

    /** Báo cho đảo đang chạy áp dụng cài đặt mới. */
    static void changed(Context c) {
        DropService svc = DropService.instance;
        if (svc != null) svc.applySettings();
    }
}
