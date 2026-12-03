package vn.islanddrop;

import android.graphics.Color;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Chủ đề của đảo — đúng bảng trong Atoll (MainWindow.Themes.cs:18-44, Services/Theme.cs:18-58).
 * Android không làm mờ được nội dung phía sau lớp phủ, nên các theme kính dùng độ mờ gần đúng
 * như Atoll khuyên: See-through 0.71 (giống hệt), Matte ~0.85, Liquid ~0.6 + viền sáng + vệt bóng.
 */
final class Themes {

    private Themes() {}

    static final int SCENE_NONE = 0, SCENE_SPRING = 1, SCENE_SUMMER = 2, SCENE_AUTUMN = 3, SCENE_WINTER = 4;
    static final int GLASS_NONE = 0, GLASS_LIQUID = 1, GLASS_CLEAR = 2, GLASS_MATTE = 3;

    static final class Theme {
        final String id, name;
        final boolean dark;
        final int island, accent;
        final String aura;          // ánh sáng đi kèm theme
        final int scene, glass;

        Theme(String id, String name, boolean dark, int island, int accent, String aura, int scene, int glass) {
            this.id = id;
            this.name = name;
            this.dark = dark;
            this.island = island;
            this.accent = accent;
            this.aura = aura;
            this.scene = scene;
            this.glass = glass;
        }

        /** Màu thân đảo đã tính (ARGB). */
        int fill() {
            if (glass != GLASS_NONE) {
                float a = glass == GLASS_CLEAR ? 0.71f : glass == GLASS_MATTE ? 0.85f : 0.62f;
                int base = dark ? Color.rgb(20, 20, 24) : Color.WHITE;
                return ((int) (a * 255) << 24) | (base & 0xFFFFFF);
            }
            if (dark) return island;
            if ((island & 0xFFFFFF) == 0) return 0xFFF6F6F9;
            return mix(island, Color.WHITE, 0.86f);
        }

        int fg() { return dark ? 0xFFFFFFFF : 0xFF1C1C1E; }
        int fg2() { return dark ? 0xFFB4B4BA : 0xFF5E5E64; }
        int playFg() { return dark ? 0xFF000000 : 0xFFFFFFFF; }

        /** Viền 1 px: tối = gradient trắng #24 → #06 trên 70% chiều cao; sáng = #16000000. */
        int rimTop() { return dark ? 0x24FFFFFF : 0x16000000; }
        int rimBottom() { return dark ? 0x06FFFFFF : 0x16000000; }

        /** Bóng: theme tối thường 0.38 / blur 34 / lệch 6; kính & sáng 0.18 / 24 / 8. */
        boolean softShadow() { return !dark || glass != GLASS_NONE; }

        /** Ô xem trước trong lưới (Atoll: nền = màu đảo; sáng = blend với trắng; Clear/Matte xám). */
        int previewBg() {
            if (glass == GLASS_CLEAR) return 0x608E8E96;
            if (glass == GLASS_MATTE) return 0xB08E8E96;
            if (dark) return island;
            return mix(island, Color.WHITE, (island & 0xFFFFFF) == 0 ? 0.95f : 0.8f);
        }
    }

    private static final Map<String, Theme> ALL = new LinkedHashMap<>();

    static {
        add(new Theme("liquid", "Liquid glass", true, 0xFF0B0B14, 0xFFB9A4FF, "none", SCENE_NONE, GLASS_LIQUID));
        add(new Theme("clear", "See-through", true, 0xFF0B0B14, 0xFF7DD3FC, "none", SCENE_NONE, GLASS_CLEAR));
        add(new Theme("matte", "Matte", true, 0xFF0B0B14, 0xFFD1D1D6, "none", SCENE_NONE, GLASS_MATTE));
        add(new Theme("spring", "Xuân", true, 0xFF1B2A22, 0xFFFF7EB6, "none", SCENE_SPRING, GLASS_NONE));
        add(new Theme("summer", "Hạ", true, 0xFF0D2638, 0xFFFFC94D, "none", SCENE_SUMMER, GLASS_NONE));
        add(new Theme("autumn", "Thu", true, 0xFF2A1A0F, 0xFFFF8A3D, "none", SCENE_AUTUMN, GLASS_NONE));
        add(new Theme("winter", "Đông", true, 0xFF0E1626, 0xFF9FD3FF, "none", SCENE_WINTER, GLASS_NONE));
        add(new Theme("midnight", "Midnight", true, 0xFF000000, 0xFF30D158, "none", SCENE_NONE, GLASS_NONE));
        add(new Theme("graphite", "Graphite", true, 0xFF1C1C1E, 0xFF0A84FF, "frost", SCENE_NONE, GLASS_NONE));
        add(new Theme("ocean", "Ocean", true, 0xFF0F2A44, 0xFF4CB8FF, "ocean", SCENE_NONE, GLASS_NONE));
        add(new Theme("forest", "Forest", true, 0xFF10291F, 0xFF34D399, "none", SCENE_NONE, GLASS_NONE));
        add(new Theme("sunset", "Sunset", true, 0xFF2B1408, 0xFFFF9F0A, "sunset", SCENE_NONE, GLASS_NONE));
        add(new Theme("rose", "Rose", true, 0xFF2E0F1C, 0xFFFF5C8A, "sunset", SCENE_NONE, GLASS_NONE));
        add(new Theme("lavender", "Lavender", true, 0xFF1F1433, 0xFFBF5AF2, "aurora", SCENE_NONE, GLASS_NONE));
        add(new Theme("neon", "Neon", true, 0xFF07070F, 0xFF00F0FF, "neon", SCENE_NONE, GLASS_NONE));
        add(new Theme("snow", "Snow", false, 0xFF000000, 0xFF0A84FF, "none", SCENE_NONE, GLASS_NONE));
        add(new Theme("sand", "Sand", false, 0xFF8A6A3B, 0xFFD97706, "none", SCENE_NONE, GLASS_NONE));
        add(new Theme("mint", "Mint", false, 0xFF2F7D62, 0xFF10B981, "none", SCENE_NONE, GLASS_NONE));
        add(new Theme("sky", "Sky", false, 0xFF2B5C8A, 0xFF3B82F6, "ocean", SCENE_NONE, GLASS_NONE));
    }

    /** Mặc định khi chưa chọn: đảo đen + aura Aurora (giống cài đặt mặc định của Atoll). */
    static final Theme DEFAULT = new Theme("default", "Mặc định", true, 0xFF000000, 0xFF30D158, "aurora", SCENE_NONE, GLASS_NONE);

    private static void add(Theme t) {
        ALL.put(t.id, t);
    }

    static Theme get(String id) {
        Theme t = ALL.get(id);
        return t != null ? t : DEFAULT;
    }

    static Map<String, Theme> all() {
        return ALL;
    }

    static int mix(int a, int b, float f) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return Color.rgb((int) (ar + (br - ar) * f), (int) (ag + (bg - ag) * f), (int) (ab + (bb - ab) * f));
    }
}
