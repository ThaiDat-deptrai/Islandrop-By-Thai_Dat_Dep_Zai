package vn.islanddrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/**
 * Bộ giao diện "kính" cho màn hình cài đặt, theo phong cách Atoll: nền tối có quầng màu,
 * thẻ kính mờ bo tròn viền sáng, công tắc lò xo, nút chọn theo nhóm, thanh trượt có vạch.
 */
final class GlassUi {

    private GlassUi() {}

    static final int FG = Color.WHITE, FG2 = 0xFFA1A1A6, FG3 = 0xFF6E6E73, GREEN = 0xFF30D158, BLUE = 0xFF0A84FF;

    static float dp(Context c) {
        return c.getResources().getDisplayMetrics().density;
    }

    static int px(Context c, float v) {
        return (int) (v * dp(c) + 0.5f);
    }

    // ---------------------------------------------------------------- nền

    /** Nền tối kiểu Atoll: gradient xanh đêm + hai quầng màu mờ (vẽ một lần, không tốn khung hình). */
    static final class Backdrop extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            p.setShader(new LinearGradient(0, 0, b.width() * 0.3f, b.height(),
                    new int[]{0xFF0B1020, 0xFF120D26, 0xFF0A0F1D}, null, Shader.TileMode.CLAMP));
            c.drawRect(b, p);
            blob(c, b.width() * 0.95f, b.height() * 0.06f, b.width() * 0.85f, 0x557C4DFF);
            blob(c, b.width() * 0.0f, b.height() * 0.55f, b.width() * 0.9f, 0x3300B0FF);
            blob(c, b.width() * 0.7f, b.height() * 1.0f, b.width() * 0.8f, 0x30D97757);
        }

        private void blob(Canvas c, float x, float y, float r, int color) {
            p.setShader(new RadialGradient(x, y, r, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, p);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
    }

    // ---------------------------------------------------------------- thẻ kính

    /** Thẻ kính: nền trắng rất mờ, viền 1dp sáng, dải bóng nhẹ ở nửa trên. */
    static Drawable glass(Context c, float radiusDp) {
        float r = radiusDp * dp(c);
        GradientDrawable base = new GradientDrawable();
        base.setCornerRadius(r);
        base.setColor(0x17FFFFFF);
        base.setStroke(Math.max(1, px(c, 1)), 0x24FFFFFF);
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x12FFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(r);
        LayerDrawable l = new LayerDrawable(new Drawable[]{base, sheen});
        return l;
    }

    static LinearLayout card(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackground(glass(c, 24));
        int pd = px(c, 16);
        v.setPadding(pd, px(c, 14), pd, px(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px(c, 12);
        v.setLayoutParams(lp);
        return v;
    }

    static TextView title(Context c, String s) {
        TextView t = text(c, s, 13, FG2, true);
        t.setPadding(0, 0, 0, px(c, 10));
        return t;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    /** Một hàng: tiêu đề (+ mô tả nhỏ) bên trái, điều khiển bên phải. */
    static LinearLayout row(Context c, String label, String sub, View right) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, px(c, 9), 0, px(c, 9));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(c, label, 15.5f, FG, false));
        if (sub != null) {
            TextView s = text(c, sub, 12.5f, FG3, false);
            s.setPadding(0, px(c, 2), px(c, 8), 0);
            texts.addView(s);
        }
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) r.addView(right);
        return r;
    }

    // ---------------------------------------------------------------- công tắc

    /** Công tắc kiểu iOS/Atoll: nền xanh #30D158 khi bật, núm trắng chạy bằng lò xo. */
    static final class Toggle extends View implements Choreographer.FrameCallback {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring pos;
        private boolean on;
        private Consumer<Boolean> listener;
        private final RectF r = new RectF();

        Toggle(Context c, boolean on, Consumer<Boolean> l) {
            super(c);
            this.on = on;
            listener = l;
            pos = new Spring(on ? 1f : 0f, 520f, 0.62f, 0.002f);
            setOnClickListener(v -> {
                this.on = !this.on;
                pos.target = this.on ? 1f : 0f;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                Choreographer.getInstance().postFrameCallback(this);
                if (listener != null) listener.accept(this.on);
            });
            setLayoutParams(new LinearLayout.LayoutParams(px(c, 51), px(c, 31)));
        }

        boolean isOn() {
            return on;
        }

        @Override
        public void doFrame(long n) {
            if (pos.step(1f / 60f)) Choreographer.getInstance().postFrameCallback(this);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), k = Math.max(0, Math.min(1, pos.value));
            p.setColor(blend(0xFF39393D, GREEN, k));
            r.set(0, 0, w, h);
            c.drawRoundRect(r, h / 2, h / 2, p);
            float th = h - px(getContext(), 4);
            float x = px(getContext(), 2) + (w - th - px(getContext(), 4)) * pos.value;
            p.setColor(Color.WHITE);
            p.setShadowLayer(px(getContext(), 3), 0, px(getContext(), 1), 0x40000000);
            r.set(x, px(getContext(), 2), x + th, px(getContext(), 2) + th);
            c.drawRoundRect(r, th / 2, th / 2, p);
            p.clearShadowLayer();
        }
    }

    // ---------------------------------------------------------------- chọn theo nhóm

    /** Nút chọn theo nhóm (Normal | Fast): viên kính tối, mục chọn sáng hơn. */
    static LinearLayout segmented(Context c, String[] opts, int sel, Consumer<Integer> l) {
        LinearLayout g = new LinearLayout(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(c, 16));
        bg.setColor(0x33000000);
        bg.setStroke(px(c, 1), 0x18FFFFFF);
        g.setBackground(bg);
        g.setPadding(px(c, 3), px(c, 3), px(c, 3), px(c, 3));
        TextView[] items = new TextView[opts.length];
        for (int i = 0; i < opts.length; i++) {
            final int idx = i;
            TextView t = text(c, opts[i], 14, FG2, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(c, 14), px(c, 7), px(c, 14), px(c, 7));
            t.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                for (int j = 0; j < items.length; j++) styleSeg(c, items[j], j == idx);
                l.accept(idx);
            });
            items[i] = t;
            styleSeg(c, t, i == sel);
            g.addView(t);
        }
        return g;
    }

    private static void styleSeg(Context c, TextView t, boolean sel) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(px(c, 13));
        d.setColor(sel ? 0x40FFFFFF : 0x00000000);
        t.setBackground(d);
        t.setTextColor(sel ? FG : FG2);
    }

    // ---------------------------------------------------------------- chip

    /** Chip có chấm màu gradient (vd "Aurora"). colors == null: vòng rỗng (None). */
    static TextView chip(Context c, String label, int[] colors, boolean sel, Runnable onClick) {
        TextView t = text(c, label, 14, sel ? FG : FG2, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        int dot = px(c, 14);
        Drawable d;
        if (colors == null) {
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setStroke(px(c, 1.5f), FG2);
            d = ring;
        } else {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
            g.setShape(GradientDrawable.OVAL);
            d = g;
        }
        d.setBounds(0, 0, dot, dot);
        t.setCompoundDrawables(d, null, null, null);
        t.setCompoundDrawablePadding(px(c, 8));
        t.setPadding(px(c, 12), px(c, 8), px(c, 14), px(c, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(c, 18));
        bg.setColor(sel ? 0x33FFFFFF : 0x00000000);
        t.setBackground(bg);
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            onClick.run();
        });
        return t;
    }

    /** Nút viên thuốc (vd "Cấp quyền"). */
    static TextView pillButton(Context c, String label, int color, Runnable onClick) {
        TextView t = text(c, label, 14, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(c, 16), px(c, 9), px(c, 16), px(c, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(c, 18));
        bg.setColor(color);
        t.setBackground(bg);
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
            onClick.run();
        });
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    // ---------------------------------------------------------------- thanh trượt

    /** Thanh trượt kiểu "Wave strength" của Atoll: khối kính, phần đã chọn sáng hơn, vạch chia, nhãn + %. */
    static final class Slider extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final String label, unit;
        private final int min, max;
        private int value;
        private final Consumer<Integer> listener;

        Slider(Context c, String label, int min, int max, int value, String unit, Consumer<Integer> l) {
            super(c);
            this.label = label;
            this.min = min;
            this.max = max;
            this.value = value;
            this.unit = unit;
            listener = l;
            tp.setColor(FG);
            tp.setTextSize(15 * c.getResources().getDisplayMetrics().scaledDensity);
            tp.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(c, 46)));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = px(getContext(), 14);
            r.set(0, 0, w, h);
            p.setColor(0x26FFFFFF);
            c.drawRoundRect(r, rad, rad, p);
            float f = (value - min) / (float) (max - min);
            r.set(0, 0, Math.max(rad * 2, w * f), h);
            p.setColor(0x3DFFFFFF);
            c.drawRoundRect(r, rad, rad, p);
            p.setColor(0x33FFFFFF);
            for (int i = 1; i < 10; i++) {
                float x = w * i / 10f;
                c.drawRect(x - 0.5f * dp(getContext()), h * 0.38f, x + 0.5f * dp(getContext()), h * 0.62f, p);
            }
            float ty = h / 2 - (tp.descent() + tp.ascent()) / 2;
            tp.setTextAlign(Paint.Align.LEFT);
            c.drawText(label, px(getContext(), 14), ty, tp);
            tp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(value + unit, w - px(getContext(), 14), ty, tp);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            getParent().requestDisallowInterceptTouchEvent(true);
            float f = Math.max(0, Math.min(1, e.getX() / Math.max(1, getWidth())));
            int v = Math.round(min + f * (max - min));
            if (v != value) {
                if ((v / 10) != (value / 10)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                value = v;
                invalidate();
            }
            if (e.getActionMasked() == MotionEvent.ACTION_UP) listener.accept(value);
            return true;
        }
    }

    static int blend(int a, int b, float f) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return Color.rgb((int) (ar + (br - ar) * f), (int) (ag + (bg - ag) * f), (int) (ab + (bb - ab) * f));
    }
}
