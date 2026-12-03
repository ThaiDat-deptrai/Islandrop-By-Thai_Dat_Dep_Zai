package vn.islanddrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/**
 * Các khối vẽ tay của bảng mở rộng, chuyển từ Atoll (Views/*.xaml):
 * đĩa than xoay (RecordView), thanh trượt dẻo (JellySlider), 24 cột sóng (Equalizer),
 * vòng tròn hẹn giờ (RingView), chấm trang (PageDots), khung lời bài hát (LyricsPane).
 * Mỗi khối tự chạy khung hình CHỈ khi đang gắn vào cửa sổ và có gì động; không cấp phát mỗi khung hình.
 */
final class PanelWidgets {

    private PanelWidgets() {}

    /** Vòng lặp khung hình dùng chung: chạy khi view gắn vào cửa sổ và active() = true. */
    abstract static class Animated extends View implements Choreographer.FrameCallback {
        private boolean posted;
        private long last;
        protected final float dp;

        Animated(Context c) {
            super(c);
            dp = c.getResources().getDisplayMetrics().density;
        }

        abstract boolean active();

        abstract void step(float dt);

        void wake() {
            if (posted || !isAttachedToWindow()) return;
            posted = true;
            last = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        public void doFrame(long now) {
            posted = false;
            float dt = last == 0 ? 1f / 60f : Math.min(0.05f, (now - last) / 1e9f);
            last = now;
            step(dt);
            invalidate();
            if (active() && isAttachedToWindow()) {
                posted = true;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            wake();
        }

        @Override
        protected void onDetachedFromWindow() {
            Choreographer.getInstance().removeFrameCallback(this);
            posted = false;
            super.onDetachedFromWindow();
        }
    }

    // ================================================================ đĩa than

    /** Đĩa than 80 dp: rãnh đĩa, ảnh bìa tròn ở giữa (bán kính 0.46), vòng sáng 0.04; quay 1 vòng / 15 s khi phát. */
    static final class RecordView extends Animated {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint artP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Matrix m = new Matrix();
        private Bitmap art;
        private float angle;
        boolean playing;
        private RadialGradient vinyl;
        private float vinylR = -1;
        private final RectF arc = new RectF();

        RecordView(Context c) {
            super(c);
        }

        void setArt(Bitmap b) {
            if (b == art) return;
            art = b;
            artP.setShader(b == null ? null : new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            invalidate();
        }

        void setPlaying(boolean pl) {
            playing = pl;
            wake();
        }

        @Override
        boolean active() {
            return playing;
        }

        @Override
        void step(float dt) {
            angle = (angle + dt * 24f) % 360f;   // 360° / 15 s
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy);
            if (vinylR != R) {
                vinylR = R;
                vinyl = new RadialGradient(cx, cy, R, new int[]{0xFF1A1A1C, 0xFF0C0C0E, 0xFF202024, 0xFF0A0A0C},
                        new float[]{0.45f, 0.7f, 0.86f, 1f}, Shader.TileMode.CLAMP);
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(vinyl);
            c.drawCircle(cx, cy, R, p);
            p.setShader(null);
            // rãnh đĩa
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.6f * dp);
            p.setColor(0x16FFFFFF);
            for (float k = 0.56f; k < 0.97f; k += 0.07f) c.drawCircle(cx, cy, R * k, p);
            // vệt phản chiếu quay theo đĩa
            c.save();
            c.rotate(angle, cx, cy);
            p.setStrokeWidth(R * 0.3f);
            p.setColor(0x0FFFFFFF);
            float rr = R * 0.75f;
            arc.set(cx - rr, cy - rr, cx + rr, cy + rr);
            c.drawArc(arc, -60, 40, false, p);
            c.drawArc(arc, 120, 40, false, p);
            // ảnh bìa
            float ar = R * 0.46f;
            p.setStyle(Paint.Style.FILL);
            if (art != null) {
                float s = Math.max(2 * ar / art.getWidth(), 2 * ar / art.getHeight());
                m.reset();
                m.setScale(s, s);
                m.postTranslate(cx - art.getWidth() * s / 2f, cy - art.getHeight() * s / 2f);
                artP.getShader().setLocalMatrix(m);
                c.drawCircle(cx, cy, ar, artP);
            } else {
                p.setColor(0xFF2C2C2E);
                c.drawCircle(cx, cy, ar, p);
            }
            c.restore();
            // vòng sáng quanh bìa + lỗ giữa
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(R * 0.04f);
            p.setColor(0x40FFFFFF);
            c.drawCircle(cx, cy, ar, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF0A0A0C);
            c.drawCircle(cx, cy, R * 0.05f, p);
        }
    }

    // ================================================================ thanh trượt dẻo

    /**
     * JellySlider của Atoll: rãnh 5 dp; nhấn thì dày lên 9 dp và hiện núm, kéo nhanh thì rãnh "lắc" như thạch.
     * listener nhận giá trị 0..1 khi thả tay.
     */
    static final class JellySlider extends Animated {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Spring thick, wobble;
        private float value;
        private boolean dragging;
        private float lastX;
        int color = Color.WHITE;
        Consumer<Float> listener;

        JellySlider(Context c) {
            super(c);
            thick = new Spring(5f, 520f, 0.55f, 0.01f);
            wobble = new Spring(0f, 300f, 0.25f, 0.002f);
        }

        void set(float v) {
            if (dragging) return;
            value = Math.max(0f, Math.min(1f, v));
            invalidate();
        }

        @Override
        boolean active() {
            return dragging || !thick.isAtRest() || !wobble.isAtRest();
        }

        @Override
        void step(float dt) {
            thick.step(dt);
            wobble.step(dt);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), cy = getHeight() / 2f, th = thick.value * dp;
            float sq = 1f + Math.max(-0.35f, Math.min(0.35f, wobble.value));   // co giãn dọc như thạch
            float hh = th * sq / 2f;
            float pad = 7 * dp;
            r.set(pad, cy - hh, w - pad, cy + hh);
            p.setColor(0x33FFFFFF);
            c.drawRoundRect(r, hh, hh, p);
            float x = pad + (w - 2 * pad) * value;
            r.set(pad, cy - hh, Math.max(pad + 2 * hh, x), cy + hh);
            p.setColor(color);
            c.drawRoundRect(r, hh, hh, p);
            float knob = (thick.value - 5f) / 4f;   // 0..1 khi nhấn
            if (knob > 0.02f) {
                p.setColor(Color.WHITE);
                p.setShadowLayer(3 * dp, 0, dp, 0x50000000);
                c.drawCircle(x, cy, 7 * dp * knob, p);
                p.clearShadowLayer();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float pad = 7 * dp;
            float v = Math.max(0f, Math.min(1f, (e.getX() - pad) / Math.max(1, getWidth() - 2 * pad)));
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    thick.target = 9f;
                    lastX = e.getX();
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    break;
                case MotionEvent.ACTION_MOVE:
                    wobble.velocity += (e.getX() - lastX) / dp * 0.06f;
                    lastX = e.getX();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    thick.target = 5f;
                    wobble.velocity -= 2.5f;
                    value = v;
                    if (listener != null) listener.accept(v);
                    wake();
                    return true;
                default:
                    break;
            }
            value = v;
            wake();
            return true;
        }
    }

    // ================================================================ 24 cột sóng

    /** 24 cột sóng nhạc (Atoll Equalizer): mỗi cột dao động riêng, cao theo mức âm "giả", màu theo ảnh bìa. */
    static final class Equalizer extends Animated {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] h = new float[24], phase = new float[24], speed = new float[24];
        private float t;
        boolean playing;
        int color = 0xFF30D158;

        Equalizer(Context c) {
            super(c);
            java.util.Random r = new java.util.Random(24);
            for (int i = 0; i < 24; i++) {
                phase[i] = r.nextFloat() * 6.28f;
                speed[i] = 5f + r.nextFloat() * 7f;
                h[i] = 0.12f;
            }
        }

        void setPlaying(boolean pl) {
            playing = pl;
            wake();
        }

        @Override
        boolean active() {
            if (playing) return true;
            for (float v : h) if (v > 0.125f) return true;
            return false;
        }

        @Override
        void step(float dt) {
            t += dt;
            for (int i = 0; i < 24; i++) {
                float target;
                if (playing) {
                    float bass = i < 6 ? 0.25f : 0f;
                    target = 0.2f + bass + 0.55f * Math.abs((float) Math.sin(t * speed[i] + phase[i]))
                            * (0.6f + 0.4f * (float) Math.sin(t * 1.7f + i * 0.4f));
                } else {
                    target = 0.12f;
                }
                float k = target > h[i] ? 18f : 7f;
                h[i] += (target - h[i]) * Math.min(1f, k * dt);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), H = getHeight();
            float pitch = w / 24f, bw = Math.max(2 * dp, pitch * 0.55f);
            p.setColor(color);
            for (int i = 0; i < 24; i++) {
                float bh = Math.max(3 * dp, H * Math.min(1f, h[i]));
                float x = i * pitch + (pitch - bw) / 2f;
                p.setAlpha((int) (140 + 115 * Math.min(1f, h[i])));
                c.drawRoundRect(x, (H - bh) / 2f, x + bw, (H + bh) / 2f, bw / 2f, bw / 2f, p);
            }
        }
    }

    // ================================================================ vòng hẹn giờ

    interface RingSource {
        float progress();     // 0..1, < 0: vòng trống

        String big();

        String small();

        int color();

        boolean running();
    }

    /** Vòng 132 dp nét 7 (Atoll TimerView): đầu vòng có chấm sáng, chữ lớn ở giữa. */
    static final class RingView extends Animated {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final RingSource src;
        private float shown = -1f;

        RingView(Context c, RingSource s) {
            super(c);
            src = s;
            float sp = c.getResources().getDisplayMetrics().scaledDensity;
            big.setTextSize(30 * sp);
            big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            big.setFontFeatureSettings("tnum");
            big.setTextAlign(Paint.Align.CENTER);
            big.setColor(Color.WHITE);
            small.setTextSize(12 * sp);
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(0xFF98989F);
        }

        @Override
        boolean active() {
            return src.running() || Math.abs(shown - src.progress()) > 0.001f;
        }

        @Override
        void step(float dt) {
            float target = src.progress();
            shown = shown < 0 || target < 0 ? target : shown + (target - shown) * Math.min(1f, dt * 10f);
        }

        void poke() {
            wake();
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, rr = Math.min(cx, cy) - 6 * dp;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(7 * dp);
            p.setColor(0x26FFFFFF);
            c.drawCircle(cx, cy, rr, p);
            float prog = shown;
            int col = src.color();
            if (prog > 0f) {
                r.set(cx - rr, cy - rr, cx + rr, cy + rr);
                p.setColor(col);
                c.drawArc(r, -90, 360 * Math.min(1f, prog), false, p);
                double a = Math.toRadians(-90 + 360 * Math.min(1f, prog));
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.WHITE);
                c.drawCircle(cx + rr * (float) Math.cos(a), cy + rr * (float) Math.sin(a), 2.4f * dp, p);
            }
            String b = src.big(), s = src.small();
            c.drawText(b, cx, cy - (big.descent() + big.ascent()) / 2f - (s.isEmpty() ? 0 : 7 * dp), big);
            if (!s.isEmpty()) c.drawText(s, cx, cy + 22 * dp, small);
        }
    }

    // ================================================================ chấm trang

    /** Chấm trang của Atoll: chấm 6 dp, chấm đang chọn giãn thành 18 dp bằng lò xo. Chạm để chuyển trang. */
    static final class PageDots extends Animated {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] wv;
        private int sel;
        Consumer<Integer> onPick;

        PageDots(Context c, int n, int sel) {
            super(c);
            wv = new float[n];
            this.sel = sel;
            for (int i = 0; i < n; i++) wv[i] = i == sel ? 18f : 6f;
        }

        void select(int s) {
            sel = s;
            wake();
        }

        @Override
        boolean active() {
            for (int i = 0; i < wv.length; i++) if (Math.abs(wv[i] - (i == sel ? 18f : 6f)) > 0.05f) return true;
            return false;
        }

        @Override
        void step(float dt) {
            for (int i = 0; i < wv.length; i++) {
                float tg = i == sel ? 18f : 6f;
                wv[i] += (tg - wv[i]) * Math.min(1f, dt * 14f);
            }
        }

        private float total() {
            float s = 0;
            for (float v : wv) s += v;
            return (s + 5f * (wv.length - 1)) * dp;
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            setMeasuredDimension((int) ((6f * wv.length + 12f + 5f * (wv.length - 1) + 16) * dp), (int) (24 * dp));
        }

        @Override
        protected void onDraw(Canvas c) {
            float x = (getWidth() - total()) / 2f, cy = getHeight() / 2f, h = 6 * dp;
            for (int i = 0; i < wv.length; i++) {
                float w = wv[i] * dp;
                float k = (wv[i] - 6f) / 12f;
                p.setColor(GlassUi.blend(0xFF5A5A60, Color.WHITE, Math.max(0, Math.min(1, k))));
                c.drawRoundRect(x, cy - h / 2, x + w, cy + h / 2, h / 2, h / 2, p);
                x += w + 5 * dp;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP && onPick != null) {
                float x = (getWidth() - total()) / 2f;
                for (int i = 0; i < wv.length; i++) {
                    float w = wv[i] * dp;
                    if (e.getX() < x + w + 2.5f * dp) {
                        if (i != sel) onPick.accept(i);
                        break;
                    }
                    x += w + 5 * dp;
                }
            }
            return true;
        }
    }

    // ================================================================ khung lời bài hát

    /**
     * Khung karaoke của Atoll (LyricsPane): dòng trước 11.5 mờ, dòng đang hát 15 đậm (phần đã hát sáng dần),
     * dòng sau 12, dòng sau nữa 11.5. Sang dòng mới: rõ dần 0.15 → 1 trong 260 ms, trượt lên 10 dp → 0.
     */
    static final class LyricsPane extends LinearLayout implements Choreographer.FrameCallback {
        private final TextView prev, cur, next, next2;
        private final float dp;
        private int shownLine = Integer.MIN_VALUE;
        private Lyrics.Result shownRes;
        private final PathInterpolator ease = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
        private boolean posted;
        private final SungSpan sung = new SungSpan();

        LyricsPane(Context c) {
            super(c);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            dp = c.getResources().getDisplayMetrics().density;
            prev = line(c, 11.5f, 0xFF6E6E73, false);
            cur = line(c, 15f, Color.WHITE, true);
            next = line(c, 12f, 0xFFA1A1A6, false);
            next2 = line(c, 11.5f, 0xFF6E6E73, false);
            cur.setMaxLines(2);
            cur.setPadding(0, (int) (5 * dp), 0, (int) (5 * dp));
        }

        private TextView line(Context c, float sp, int color, boolean bold) {
            TextView t = GlassUi.text(c, "", sp, color, bold);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(!bold);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            addView(t, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            return t;
        }

        @Override
        public void doFrame(long now) {
            posted = false;
            update();
            if (isAttachedToWindow()) {
                posted = true;
                Choreographer.getInstance().postFrameCallbackDelayed(this, 40);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!posted) {
                posted = true;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            Choreographer.getInstance().removeFrameCallback(this);
            posted = false;
            super.onDetachedFromWindow();
        }

        private void update() {
            Lyrics.Result res = Lyrics.current();
            MediaState m = MediaListener.current;
            if (res.status != Lyrics.SYNCED || m == null) {
                if (res != shownRes) {
                    shownRes = res;
                    shownLine = Integer.MIN_VALUE;
                    prev.setText("");
                    next2.setText("");
                    String msg;
                    switch (res.status) {
                        case Lyrics.LOADING: msg = "Đang tìm lời bài hát…"; break;
                        case Lyrics.PLAIN: msg = res.lines.length > 0 ? res.lines[0] : ""; break;
                        case Lyrics.INSTRUMENTAL: msg = "♪  Nhạc không lời"; break;
                        default: msg = "Không có lời cho bài này"; break;
                    }
                    cur.setText(msg);
                    cur.setTextColor(res.status == Lyrics.PLAIN ? Color.WHITE : 0xFF8E8E93);
                    next.setText(res.status == Lyrics.PLAIN ? "Lời chưa đồng bộ thời gian" : "");
                }
                return;
            }
            long pos = m.currentPosition() + 200;
            int i = res.lineAt(pos);
            if (res != shownRes || i != shownLine) {
                boolean animate = res == shownRes;
                shownRes = res;
                shownLine = i;
                prev.setText(i - 1 >= 0 ? res.lines[i - 1] : "");
                String curText = i >= 0 ? (res.lines[i].isEmpty() ? "♪" : res.lines[i]) : "♪";
                cur.setText(curText, TextView.BufferType.SPANNABLE);
                sung.bind((android.text.Spannable) cur.getText());   // tô trên CHÍNH bản TextView đang hiện
                cur.setTextColor(Color.WHITE);
                next.setText(i + 1 < res.lines.length ? res.lines[i + 1] : "");
                next2.setText(i + 2 < res.lines.length ? res.lines[i + 2] : "");
                if (animate) {
                    cur.setAlpha(0.15f);
                    cur.setTranslationY(10 * dp);
                    cur.animate().alpha(1f).translationY(0).setDuration(260).setInterpolator(ease).start();
                    next.setAlpha(0.3f);
                    next.animate().alpha(1f).setDuration(320).start();
                }
            }
            // tô sáng dần phần đã hát (đổi span trên Spannable của TextView → tự vẽ lại)
            if (i >= 0) sung.update(res.progress(i, pos));
        }
    }

    /** Span tô phần đã hát: chữ trắng, phần chưa hát xám 55%. Không tạo object mới mỗi khung hình. */
    static final class SungSpan {
        private android.text.Spannable text = new android.text.SpannableString("");
        private final android.text.style.ForegroundColorSpan dim =
                new android.text.style.ForegroundColorSpan(0x8CFFFFFF);
        private int cut = -1;

        void bind(android.text.Spannable s) {
            text = s;
            cut = -1;
            update(0f);
        }

        /** @return true nếu vị trí cắt đổi */
        boolean update(float f) {
            int n = text.length();
            int c = Math.round(n * f);
            if (c == cut) return false;
            cut = c;
            text.removeSpan(dim);
            if (c < n) text.setSpan(dim, c, n, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return true;
        }
    }
}
