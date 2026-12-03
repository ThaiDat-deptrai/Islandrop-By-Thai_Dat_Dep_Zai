package vn.islanddrop;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Random;

/**
 * Cảnh 4 mùa vẽ BÊN TRONG viên thuốc thu gọn — chuyển từ Atoll (Views/SeasonView.cs, chế độ Compact):
 * Xuân 7 cánh hoa + thảm cỏ; Hạ 2 lớp sóng + dải cát; Thu 6 lá (×0.7) + ánh ấm; Đông 16 bông tuyết (×0.8)
 * + ánh nến lập loè + sương giá góc + ngọn lửa nhỏ. Hạt dùng Random(7), toạ độ X theo tỉ lệ bề ngang.
 * Không cấp phát mỗi khung hình: shader tạo sẵn ở toạ độ đơn vị rồi vẽ bằng phép biến đổi canvas.
 */
final class Seasons {

    private final int scene;
    private final int n;
    private final float[] x, y, vx, vy, size, phase, angle, spin;
    private final int[] col;
    private final Random rnd = new Random(7);
    private float w = 1, h = 1, t;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    // shader dựng sẵn (đơn vị: bán kính 1 tại gốc toạ độ)
    private static final RadialGradient WARM = new RadialGradient(0, 0, 1, 0x55FF8A3D, 0x00FF8A3D, Shader.TileMode.CLAMP);
    private static final RadialGradient CANDLE = new RadialGradient(0, 0, 1, 0xFFFFA84A, 0x00FFA84A, Shader.TileMode.CLAMP);
    private static final RadialGradient FROST = new RadialGradient(0, 0, 1, 0x3AE8F4FF, 0x00E8F4FF, Shader.TileMode.CLAMP);
    private LinearGradient meadow, sea0, sea1;
    private float shaderH = -1;

    private static final int[] PETALS = {0xE6FFB7D5, 0xE6FFD6E7, 0xDDFF8FBF, 0xE6FFFFFF};
    private static final int[] LEAVES = {0xF0FF8A3D, 0xF0E8452C, 0xF0FFC13B, 0xF0B86B2E, 0xF0D95D1E};

    Seasons(int scene) {
        this.scene = scene;
        n = scene == Themes.SCENE_SPRING ? 18 : scene == Themes.SCENE_AUTUMN ? 16 : scene == Themes.SCENE_WINTER ? 46 : 0;
        x = new float[n]; y = new float[n]; vx = new float[n]; vy = new float[n];
        size = new float[n]; phase = new float[n]; angle = new float[n]; spin = new float[n]; col = new int[n];
        for (int i = 0; i < n; i++) spawn(i, true);
    }

    private float rf(float a, float b) {
        return a + rnd.nextFloat() * (b - a);
    }

    private void spawn(int i, boolean initial) {
        x[i] = rnd.nextFloat();
        y[i] = initial ? rnd.nextFloat() * Math.max(1, h) : -8 - rnd.nextFloat() * 20;
        phase[i] = rnd.nextFloat() * 6.2832f;
        angle[i] = rnd.nextFloat() * 360;
        spin[i] = (rnd.nextFloat() - 0.5f) * 160;
        switch (scene) {
            case Themes.SCENE_SPRING:
                size[i] = rf(3, 5.5f); vy[i] = rf(11, 20); vx[i] = rf(8, 18); col[i] = PETALS[rnd.nextInt(PETALS.length)];
                break;
            case Themes.SCENE_AUTUMN:
                size[i] = rf(4.5f, 8); vy[i] = rf(10, 20); vx[i] = rf(-4, 4); col[i] = LEAVES[rnd.nextInt(LEAVES.length)];
                break;
            default:
                size[i] = rf(0.8f, 2.7f); vy[i] = 9 + 9 * size[i]; vx[i] = rf(-7, -3); col[i] = 0xF0FFFFFF;
                break;
        }
    }

    /** dt (giây, kẹp 0.1); w/h tính theo dp như Atoll. */
    void step(float dt, float wDp, float hDp) {
        dt = Math.min(dt, 0.1f);
        w = wDp;
        h = hDp;
        t += dt;
        boolean winter = scene == Themes.SCENE_WINTER, autumn = scene == Themes.SCENE_AUTUMN;
        for (int i = 0; i < n; i++) {
            float sway = (float) Math.sin(t * (winter ? 1.3 : 1.8) + phase[i]);
            x[i] += (vx[i] + sway * (winter ? 6 : 14)) * dt / w;
            y[i] += vy[i] * dt * (autumn ? 0.75f + 0.35f * Math.abs(sway) : 1);
            angle[i] += spin[i] * dt * (0.6f + 0.4f * sway);
            if (y[i] > h + 8 || x[i] < -0.06f || x[i] > 1.06f) spawn(i, false);
        }
    }

    /** Vẽ trong khung (đơn vị dp; canvas đã dịch tới góc trên-trái và phóng theo dp). */
    void draw(Canvas c) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        switch (scene) {
            case Themes.SCENE_SPRING: spring(c); break;
            case Themes.SCENE_SUMMER: summer(c); break;
            case Themes.SCENE_AUTUMN: autumn(c); break;
            case Themes.SCENE_WINTER: winter(c); break;
            default: break;
        }
        p.setShader(null);
    }

    private void ensureLinear() {
        if (shaderH == h) return;
        shaderH = h;
        meadow = new LinearGradient(0, 0.55f * h, 0, h, 0x0040A050, 0x5540A050, Shader.TileMode.CLAMP);
        sea0 = new LinearGradient(0, h - 8.5f, 0, h, 0xE02EA8D8, 0xF00B4F86, Shader.TileMode.CLAMP);
        sea1 = new LinearGradient(0, h - 6.5f, 0, h, 0xF0167FB8, 0xF00B4F86, Shader.TileMode.CLAMP);
    }

    private void spring(Canvas c) {
        ensureLinear();
        p.setShader(meadow);
        c.drawRect(0, 0.55f * h, w, h, p);
        p.setShader(null);
        for (int i = 0; i < Math.min(7, n); i++) {
            p.setColor(col[i]);
            int s = c.save();
            c.translate(x[i] * w, y[i]);
            c.rotate(angle[i]);
            r.set(-size[i], -size[i] * 0.55f, size[i], size[i] * 0.55f);
            c.drawOval(r, p);
            c.restoreToCount(s);
        }
    }

    private void summer(Canvas c) {
        ensureLinear();
        float seaTop = h - 7;
        for (int layer = 0; layer < 2; layer++) {
            float y0 = seaTop + layer * 2;
            path.reset();
            path.moveTo(0, h + 2);
            for (float xx = 0; xx <= w + 6; xx += 6) {
                path.lineTo(xx, y0 + (float) Math.sin(xx * 0.045 + t * (1.6 + 0.7 * layer) + 2 * layer) * 1.2f);
            }
            path.lineTo(w + 6, h + 2);
            path.close();
            p.setShader(layer == 0 ? sea0 : sea1);
            c.drawPath(path, p);
        }
        p.setShader(null);
        p.setColor(0xFFE8C98A);
        c.drawRect(0.7f * w, h - 2.5f, w, h, p);
    }

    private void autumn(Canvas c) {
        radial(c, WARM, 0.5f * w, 1.1f * h, 0.7f * w, 1.2f * h, 255);
        for (int i = 0; i < Math.min(6, n); i++) {
            float s = size[i] * 0.7f;
            int sv = c.save();
            c.translate(x[i] * w, y[i]);
            c.rotate(angle[i]);
            c.scale(s, s * (0.75f + 0.25f * Math.abs((float) Math.cos(angle[i] * 0.05))));   // lật lộn
            path.reset();
            path.moveTo(-1, 0);
            path.cubicTo(-0.4f, -0.75f, 0.5f, -0.6f, 1, 0);
            path.cubicTo(0.5f, 0.6f, -0.4f, 0.75f, -1, 0);
            path.close();
            p.setColor(col[i]);
            c.drawPath(path, p);
            p.setColor(0x705A2A10);
            p.setStrokeWidth(0.6f / s);
            p.setStyle(Paint.Style.STROKE);
            c.drawLine(-0.8f, 0, 0.8f, 0, p);
            p.setStyle(Paint.Style.FILL);
            c.restoreToCount(sv);
        }
    }

    private void winter(Canvas c) {
        float flicker = 0.8f + 0.12f * (float) Math.sin(9.1 * t) + 0.08f * (float) Math.sin(23.7 * t + 1);
        radial(c, CANDLE, 0.08f * w, 1.05f * h, 0.35f * w, 1.6f * h, (int) (0x80 * flicker));
        radial(c, FROST, 0, 0, 0.15f * w, 0.9f * h, 255);
        radial(c, FROST, w, 0, 0.15f * w, 0.9f * h, 255);
        radial(c, FROST, w, h, 0.15f * w, 0.9f * h, 255);
        p.setColor(0xF0FFFFFF);
        for (int i = 0; i < Math.min(16, n); i++) c.drawCircle(x[i] * w, y[i], size[i] * 0.8f, p);
        p.setColor(0xFFFFA83A);
        float ry = 2.8f + 0.3f * (float) Math.sin(11 * t);
        r.set(12 - 1.6f, h - 6 - ry, 12 + 1.6f, h - 6 + ry);
        c.drawOval(r, p);
    }

    /** Quầng elip: shader bán kính 1 được phóng thành rx × ry tại (cx, cy). */
    private void radial(Canvas c, RadialGradient g, float cx, float cy, float rx, float ry, int alpha) {
        int s = c.save();
        c.translate(cx, cy);
        c.scale(Math.max(0.01f, rx), Math.max(0.01f, ry));
        p.setShader(g);
        p.setAlpha(alpha);
        c.drawCircle(0, 0, 1, p);
        p.setAlpha(255);
        p.setShader(null);
        c.restoreToCount(s);
    }

    // ---------------------------------------------------------------- xem trước trong lưới chủ đề

    private static final Seasons[] PREVIEW = new Seasons[5];

    /** Vẽ cảnh tĩnh (đã chạy trước 2 giây như Atoll) vào ô xem trước; rect theo px. */
    static void drawPreview(Canvas c, int scene, RectF rect, float dp) {
        if (scene == Themes.SCENE_NONE) return;
        float wDp = rect.width() / dp, hDp = rect.height() / dp;
        Seasons s = PREVIEW[scene];
        if (s == null) {
            s = new Seasons(scene);
            for (int i = 0; i < 40; i++) s.step(0.05f, wDp, hDp);
            PREVIEW[scene] = s;
        }
        s.w = wDp;
        s.h = hDp;
        int sv = c.save();
        c.translate(rect.left, rect.top);
        c.scale(dp, dp);
        s.draw(c);
        c.restoreToCount(sv);
    }
}
