package vn.islanddrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Bảng mở rộng của đảo (kiểu Atoll): 8 trang vuốt ngang — Nhạc + karaoke, Thời tiết, Hẹn giờ /
 * Pomodoro / Bấm giờ, Ghi chú, Bộ nhớ tạm, Nhắc nhở, Ứng dụng, Hệ thống.
 * Đầu bảng: tên trang · chấm trang (lò xo 6 → 18 dp) · đồng hồ. Đổi trang bằng hiệu ứng Reveal
 * (trượt ±26 dp, phóng 0.98 → 1) và chiều cao co giãn theo trang mới.
 */
final class PanelView extends LinearLayout {

    interface Host {
        MediaState media();

        void mediaPlayPause();

        void mediaSkip(int dir);

        void mediaSeek(long ms);

        /** Mở app đang phát nhạc. */
        void openMediaApp();

        boolean hasMediaAccess();

        void openMediaAccessSettings();

        List<ShareTargets.Target> quickApps();

        void launch(ShareTargets.Target t);

        void addQuickApps();

        long timerRemaining();   // <= 0: không chạy

        long timerTotal();

        void startTimer(long ms);

        void addTimer(long ms);

        void cancelTimer();

        /** -1 không chạy; 0 tập trung; 1 nghỉ ngắn; 2 nghỉ dài. */
        int pomoPhase();

        int pomoRound();

        void startPomodoro();

        void skipPomodoro();

        long stopwatchElapsed();

        boolean stopwatchRunning();

        void stopwatchToggle();

        void stopwatchReset();

        /** Chép chữ vào bộ nhớ tạm (không bật thẻ "Đã sao chép" của chính app). */
        void copyText(String s);

        /** Cho cửa sổ bảng nhận bàn phím (khi gõ ghi chú / nhắc nhở / thành phố). */
        void setPanelFocusable(boolean on);

        void closePanel();

        void touched();

        /** Tắt Trợ năng 5 phút rồi tự bật lại (app ngân hàng). */
        void pauseAccessibility();
    }

    static final int P_MUSIC = 0, P_WEATHER = 1, P_TIMER = 2, P_NOTES = 3, P_CLIPS = 4, P_REMIND = 5,
            P_APPS = 6, P_SYSTEM = 7, P_HOME = 8;
    private static final String[] TITLES = {"Nhạc", "Thời tiết", "Hẹn giờ", "Ghi chú", "Bộ nhớ tạm",
            "Nhắc nhở", "Ứng dụng", "Hệ thống", "Nhà"};
    private static final int N = TITLES.length;
    /** Trang mở lần trước (mở lại bảng vào đúng trang đó). */
    static int lastPage = P_APPS;
    private static int timerMode = -1;

    final Host host;
    final float dp;
    private final int accent;
    private final TextView title, clock;
    private final PanelWidgets.PageDots dots;
    private final FrameLayout body;
    private final int maxBodyH;
    private int page = -1;
    private View pageView;
    private Runnable pageRefresh;
    private boolean typing;
    private ValueAnimator heightAnim;
    private float visH = -1f;
    private final PathInterpolator easeOut = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", Locale.US);
    private int tick;

    PanelView(Context c, Host host, int startPage) {
        super(c);
        this.host = host;
        dp = c.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        Themes.Theme th = Themes.get(IslandSettings.theme(c));
        accent = th.accent;
        int base = th.dark && th.glass == Themes.GLASS_NONE ? th.island : 0xFF101014;
        if ((base & 0xFFFFFF) == 0) base = 0xFF000000;
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Themes.mix(base, Color.WHITE, 0.07f), base, base});
        bg.setCornerRadius(34 * dp);
        bg.setStroke(Math.max(1, (int) dp), 0x1FFFFFFF);
        setBackground(bg);
        // hàng trên cùng chừa chỗ cho thanh trạng thái + camera
        setPadding(px(16), px(40), px(16), px(16));
        setElevation(18 * dp);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                // visH: chiều cao đang hiện khi co giãn (cắt bằng outline — chạy trên GPU, không đổi cỡ cửa sổ)
                int h = visH < 0 ? v.getHeight() : Math.min(v.getHeight(), (int) visH);
                o.setRoundRect(0, 0, v.getWidth(), Math.max(1, h), 34 * dp);
            }
        });
        setClipToOutline(true);
        maxBodyH = (int) (c.getResources().getDisplayMetrics().heightPixels * 0.6f);

        // ---- đầu bảng
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        title = GlassUi.text(c, "", 13.5f, Color.WHITE, true);
        title.setSingleLine(true);
        head.addView(title, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        order = visibleOrder(c);
        if (pos(startPage) < 0) startPage = order[0];   // trang mở đầu bị ẩn → trang đầu tiên
        dots = new PanelWidgets.PageDots(c, order.length, pos(startPage));
        dots.onPick = i -> {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            select(order[i], i > pos(page) ? 1 : -1);
        };
        head.addView(dots);
        clock = GlassUi.text(c, "", 13.5f, 0xFFA1A1A6, true);
        clock.setGravity(Gravity.END);
        clock.setFontFeatureSettings("tnum");
        head.addView(clock, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addView(head);

        body = new FrameLayout(c);
        LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = px(10);
        addView(body, blp);
        select(startPage, 0);
    }

    // ---- thứ tự / ẩn trang (người dùng chỉnh trong app: Dynamic → Bảng đảo)

    /** Các trang đang hiện, theo thứ tự người dùng xếp. */
    private int[] order = {P_MUSIC};

    static String[] titles() {
        return TITLES;
    }

    /** Thứ tự đầy đủ (gồm trang ẩn): "panel_order" = "0,1,2…"; trang mới thêm sau này tự nối vào cuối. */
    static int[] fullOrder(Context c) {
        String s = c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).getString("panel_order", "");
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (String x : s.split(",")) {
            try {
                int v = Integer.parseInt(x.trim());
                if (v >= 0 && v < N && !out.contains(v)) out.add(v);
            } catch (NumberFormatException ignored) {
                // bỏ qua
            }
        }
        for (int i = 0; i < N; i++) if (!out.contains(i)) out.add(i);
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    static java.util.Set<String> hiddenPages(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .getStringSet("panel_hidden", java.util.Collections.emptySet());
    }

    static int[] visibleOrder(Context c) {
        java.util.Set<String> hid = hiddenPages(c);
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (int p : fullOrder(c)) {
            if (hid.contains(String.valueOf(p))) continue;
            if (p == P_HOME && !HomeLink.control(c)) continue;   // trang Nhà chỉ hiện khi bật điều khiển nhà
            out.add(p);
        }
        if (out.isEmpty()) out.add(P_MUSIC);   // không cho ẩn hết
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /** Vị trí của trang p trong thứ tự đang hiện (-1 nếu ẩn). */
    private int pos(int p) {
        for (int i = 0; i < order.length; i++) if (order[i] == p) return i;
        return -1;
    }

    int px(float v) {
        return (int) (v * dp + 0.5f);
    }

    // ---------------------------------------------------------------- mở / đóng

    /** Nở ra từ viên đảo (pillW x pillH ở giữa mép trên). */
    void animateOpen(float pillW, float pillH) {
        post(() -> {
            setPivotX(getWidth() / 2f);
            setPivotY(0f);
            setScaleX(Math.max(0.05f, pillW / Math.max(1, getWidth())));
            setScaleY(Math.max(0.05f, pillH / Math.max(1, getHeight())));
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                ch.setAlpha(0f);
                ch.setTranslationY(-8 * dp);
                ch.animate().alpha(1f).translationY(0).setStartDelay(110 + i * 50L).setDuration(300)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            animate().scaleX(1f).scaleY(1f).setDuration(460)
                    .setInterpolator(new OvershootInterpolator(0.9f)).start();
        });
    }

    /** Thu về viên đảo rồi gọi done. */
    void animateClose(float pillW, float pillH, Runnable done) {
        stopTyping();
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).animate().alpha(0f).setStartDelay(0).setDuration(110).start();
        animate().scaleX(Math.max(0.05f, pillW / Math.max(1, getWidth())))
                .scaleY(Math.max(0.05f, pillH / Math.max(1, getHeight())))
                .setDuration(240).setInterpolator(new DecelerateInterpolator(1.6f))
                .withEndAction(done).start();
    }

    boolean typing() {
        return typing;
    }

    // ---------------------------------------------------------------- chạm: vuốt ngang đổi trang

    private float downX, downY;
    private boolean swiping;
    private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        host.touched();
        if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
            // đang gõ: chạm bàn phím cũng là "bên ngoài" → bỏ qua
            if (!typing) host.closePanel();
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX();
                downY = e.getRawY();
                swiping = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                if (!swiping && Math.abs(dx) > slop * 1.5f && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                    swiping = true;
                    return true;
                }
                break;
            default:
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float dx = e.getRawX() - downX;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX();
                downY = e.getRawY();
                swiping = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!swiping && Math.abs(dx) > slop * 1.5f) swiping = true;
                if (swiping && pageView != null) {
                    int ps = pos(page);
                    boolean edge = (dx > 0 && ps == 0) || (dx < 0 && ps == order.length - 1);
                    pageView.setTranslationX(dx * (edge ? 0.18f : 0.45f));   // mép đầu/cuối: kéo nặng tay
                    pageView.setAlpha(1f - Math.min(0.6f, Math.abs(dx) / (getWidth() * 1.4f)));
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (swiping) {
                    swiping = false;
                    int ps = pos(page);
                    int to = dx < -56 * dp ? ps + 1 : dx > 56 * dp ? ps - 1 : ps;
                    if (to != ps && to >= 0 && to < order.length) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        select(order[to], to > ps ? 1 : -1);
                    } else if (pageView != null) {
                        pageView.animate().translationX(0).alpha(1f).setDuration(380)
                                .setInterpolator(new OvershootInterpolator(1.2f)).start();
                    }
                }
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
            if (typing) stopTyping();
            else host.closePanel();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------------------------------------------------------------- trang

    int page() {
        return page;
    }

    /** dir: 0 = không hiệu ứng, ±1 = hướng trượt. */
    void select(int p, int dir) {
        if (typing) stopTyping();
        int oldH = body.getHeight();
        int oldTotal = getHeight();
        page = p;
        lastPage = p;
        title.setText(TITLES[p]);
        dots.select(Math.max(0, pos(p)));
        body.removeAllViews();
        if (cache[p] == null) buildPage(p);
        View sc = cache[p];
        pageRefresh = refreshers[p];
        sc.animate().cancel();
        sc.setAlpha(1f);
        sc.setTranslationX(0);
        sc.setScaleX(1f);
        sc.setScaleY(1f);
        pageView = sc;
        body.addView(sc, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // trang dùng lại: cập nhật dữ liệu ngay — nhưng KHÔNG chạy khi đang dựng lại (rebuild → select →
        // refresh → rebuild … từng gây tràn ngăn xếp/crash); lúc đó trang vừa dựng xong đã mới sẵn
        if (pageRefresh != null && !rebuilding) pageRefresh.run();
        updateClock();
        schedulePrebuild();
        if (dir == 0 || oldH <= 0) return;
        // Reveal của Atoll — vẽ qua lớp GPU (withLayer) để mờ/trượt không phải vẽ lại nội dung mỗi khung
        sc.setAlpha(0f);
        sc.setTranslationX(26 * dp * dir);
        sc.setScaleX(0.98f);
        sc.setScaleY(0.98f);
        sc.animate().alpha(1f).translationX(0).scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(easeOut)
                .withLayer().start();
        animateHeight(oldH, oldTotal);
    }

    // ---- bộ đệm trang: trang đã dựng được giữ lại (vuốt qua lại không phải dựng lại), trang kế bên dựng sẵn lúc rảnh

    private final View[] cache = new View[N];
    private final Runnable[] refreshers = new Runnable[N];

    /** Dựng trang p vào bộ đệm (không gắn vào màn hình). */
    private void buildPage(int p) {
        Runnable keep = pageRefresh;
        pageRefresh = null;
        View content;
        switch (p) {
            case P_MUSIC: content = buildMusic(); break;
            case P_WEATHER: content = buildWeather(); break;
            case P_TIMER: content = buildTimer(); break;
            case P_NOTES: content = buildNotes(); break;
            case P_CLIPS: content = buildClips(); break;
            case P_REMIND: content = buildReminders(); break;
            case P_APPS: content = buildApps(); break;
            case P_HOME: content = buildHome(); break;
            default: content = buildSystem(); break;
        }
        MaxScroll sc = new MaxScroll(getContext(), maxBodyH);
        sc.addView(content);
        cache[p] = sc;
        refreshers[p] = pageRefresh;
        pageRefresh = keep;
    }

    private final Runnable prebuild = () -> {
        // dựng trang kế tiếp theo hướng hay vuốt (phải trước, rồi trái) — mỗi lần một trang cho khỏi khựng
        for (int d : new int[]{1, -1}) {
            int qi = pos(page) + d;
            if (qi < 0 || qi >= order.length) continue;
            int q = order[qi];
            if (cache[q] == null) {
                buildPage(q);
                schedulePrebuild();
                return;
            }
        }
    };

    private void schedulePrebuild() {
        removeCallbacks(prebuild);
        postDelayed(prebuild, 520);   // sau khi hiệu ứng chuyển trang (440 ms) xong
    }

    /** Dựng lại trang hiện tại (dữ liệu đổi), chiều cao co giãn mượt. */
    void rebuild() {
        if (rebuilding || page < 0) return;   // chặn dựng lại lồng nhau
        rebuilding = true;
        try {
            int oldH = body.getHeight();
            int oldTotal = getHeight();
            int keepScroll = pageView instanceof ScrollView ? ((ScrollView) pageView).getScrollY() : 0;
            int p = page;
            page = -1;
            cache[p] = null;
            select(p, 0);
            if (pageView instanceof ScrollView) pageView.post(() -> ((ScrollView) pageView).scrollTo(0, keepScroll));
            if (oldH > 0) animateHeight(oldH, oldTotal);
        } finally {
            rebuilding = false;
        }
    }

    private boolean rebuilding;

    /**
     * Co giãn chiều cao KHÔNG đổi cỡ cửa sổ mỗi khung hình (rất nặng với cửa sổ nổi):
     * cửa sổ đổi cỡ đúng 1 lần (lớn lên: ngay; nhỏ lại: lúc kết thúc), phần nhìn thấy cắt bằng outline bo tròn.
     */
    private void animateHeight(int oldH, int oldTotal) {
        int w = body.getWidth();
        if (w <= 0 || oldTotal <= 0) return;
        pageView.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxBodyH, MeasureSpec.AT_MOST));
        int newH = pageView.getMeasuredHeight();
        if (heightAnim != null) heightAnim.cancel();
        if (Math.abs(newH - oldH) < 2) {
            visH = -1f;
            invalidateOutline();
            return;
        }
        int newTotal = oldTotal - oldH + newH;
        ViewGroup.LayoutParams lp = body.getLayoutParams();
        boolean shrink = newH < oldH;
        if (shrink) {   // giữ cửa sổ cỡ cũ tới khi thu xong
            lp.height = oldH;
            body.setLayoutParams(lp);
        }
        visH = oldTotal;
        invalidateOutline();
        heightAnim = ValueAnimator.ofFloat(0f, 1f);
        heightAnim.setDuration(440);
        heightAnim.setInterpolator(new OvershootInterpolator(0.8f));   // co giãn hơi nảy như Atoll (H spring k300/c22)
        heightAnim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            visH = oldTotal + (newTotal - oldTotal) * f;
            invalidateOutline();
        });
        heightAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;

            @Override
            public void onAnimationCancel(android.animation.Animator a) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                if (cancelled) return;
                visH = -1f;
                invalidateOutline();
                if (shrink) {
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    body.setLayoutParams(lp);
                }
            }
        });
        heightAnim.start();
    }

    /** Gọi định kỳ (~2 lần/giây) khi bảng đang mở. */
    void refresh() {
        tick++;
        updateClock();
        if (pageRefresh != null) pageRefresh.run();
    }

    private void updateClock() {
        clock.setText(clockFmt.format(new Date()));
    }

    /** ScrollView có chiều cao tối đa; ngắn hơn thì ôm nội dung. */
    private static final class MaxScroll extends ScrollView {
        private final int max;

        MaxScroll(Context c, int max) {
            super(c);
            this.max = max;
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setFillViewport(true);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            super.onMeasure(ws, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
        }
    }

    // ================================================================ NHẠC

    private int artColorFor;
    private android.graphics.Bitmap artColorBmp;

    private int artColor(MediaState m) {
        if (m.art == null) return accent;
        if (m.art != artColorBmp) {
            artColorBmp = m.art;
            artColorFor = PillView.dominantColor(m.art);
        }
        return artColorFor;
    }

    private View buildMusic() {
        Context c = getContext();
        if (!host.hasMediaAccess()) {
            return hint("Cho phép IslandDrop đọc nhạc đang phát để điều khiển ngay trên đảo.",
                    "Cho phép", host::openMediaAccessSettings);
        }
        MediaState m0 = host.media();
        if (m0 == null) {
            LinearLayout col = (LinearLayout) hint("Chưa có nhạc đang phát.\nMở Spotify, YouTube Music, Zing MP3… rồi phát một bài.", null, null);
            pageRefresh = () -> {
                if (host.media() != null) rebuild();
            };
            return col;
        }
        final MediaState shown = m0;
        int col0 = artColor(m0);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);

        // đĩa than + tên bài
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        PanelWidgets.RecordView rec = new PanelWidgets.RecordView(c);
        rec.setArt(m0.art);
        rec.setPlaying(m0.playing);
        top.addView(rec, new LayoutParams(px(80), px(80)));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(VERTICAL);
        texts.setPadding(px(14), 0, 0, 0);
        TextView t1 = GlassUi.text(c, m0.title, 16.5f, Color.WHITE, true);
        t1.setSingleLine(true);
        t1.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        t1.setMarqueeRepeatLimit(-1);
        t1.setSelected(true);   // tên dài tự chạy ngang
        texts.addView(t1);
        TextView t2 = GlassUi.text(c, m0.artist, 13.5f, 0xFFAEAEB2, false);
        t2.setSingleLine(true);
        t2.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(t2);
        TextView t3 = GlassUi.text(c, appName(m0.pkg), 11.5f, col0, true);
        t3.setPadding(0, px(4), 0, 0);
        texts.addView(t3);
        top.addView(texts, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // chạm đĩa than / tên bài: mở app nhạc
        top.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.openMediaApp();
        });
        col.addView(top);

        // thanh tua
        PanelWidgets.JellySlider seek = new PanelWidgets.JellySlider(c);
        seek.color = Color.WHITE;
        seek.listener = f -> {
            MediaState m = host.media();
            if (m != null && m.duration > 0) host.mediaSeek((long) (f * m.duration));
        };
        LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(28));
        slp.topMargin = px(10);
        col.addView(seek, slp);
        LinearLayout times = new LinearLayout(c);
        times.setPadding(px(7), 0, px(7), 0);
        TextView el = small(), rem = small();
        rem.setGravity(Gravity.END);
        times.addView(el, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        times.addView(rem, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(times);

        // điều khiển: lùi · phát (tròn trắng 52) · tới
        LinearLayout ctl = new LinearLayout(c);
        ctl.setGravity(Gravity.CENTER);
        ctl.addView(ctlButton(R.drawable.ic_prev, 30, false, () -> host.mediaSkip(-1)));
        ImageView play = ctlButton(m0.playing ? R.drawable.ic_pause : R.drawable.ic_play, 52, true, host::mediaPlayPause);
        ctl.addView(play);
        ctl.addView(ctlButton(R.drawable.ic_next, 30, false, () -> host.mediaSkip(1)));
        col.addView(ctl);

        // 24 cột sóng
        PanelWidgets.Equalizer eq = new PanelWidgets.Equalizer(c);
        eq.color = col0;
        eq.setPlaying(m0.playing);
        LayoutParams elp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(26));
        elp.topMargin = px(6);
        col.addView(eq, elp);

        // lời bài hát
        if (IslandSettings.lyrics(c)) {
            PanelWidgets.LyricsPane lp = new PanelWidgets.LyricsPane(c);
            lp.setBackground(tileBg(18));
            lp.setPadding(px(12), px(10), px(12), px(10));
            LayoutParams llp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = px(10);
            lp.setMinimumHeight(px(104));
            col.addView(lp, llp);
        }

        Runnable upd = () -> {
            MediaState m = host.media();
            if (m == null || !TextUtils.equals(m.title, shown.title) || !TextUtils.equals(m.pkg, shown.pkg)) {
                rebuild();   // đổi bài / tắt nhạc
                return;
            }
            play.setImageResource(m.playing ? R.drawable.ic_pause : R.drawable.ic_play);
            rec.setPlaying(m.playing);
            eq.setPlaying(m.playing);
            if (m.art != null) rec.setArt(m.art);
            long pos = m.currentPosition();
            seek.set(m.duration > 0 ? pos / (float) m.duration : 0f);
            el.setText(fmt(pos));
            rem.setText(m.duration > 0 ? "-" + fmt(m.duration - pos) : "");
        };
        upd.run();
        pageRefresh = upd;
        return col;
    }

    private String appName(String pkg) {
        try {
            android.content.pm.PackageManager pm = getContext().getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return "";
        }
    }

    private ImageView ctlButton(int icon, int sizeDp, boolean primary, Runnable action) {
        ImageView b = new ImageView(getContext());
        b.setImageResource(icon);
        int pad = px(primary ? 13 : 9);
        b.setPadding(pad, pad, pad, pad);
        if (primary) {
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(Color.WHITE);
            b.setBackground(d);
            b.setColorFilter(Color.BLACK);
        }
        b.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            v.animate().scaleX(0.82f).scaleY(0.82f).setDuration(80)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(220)
                            .setInterpolator(new OvershootInterpolator(2.4f)).start()).start();
            action.run();
        });
        int s = px(primary ? sizeDp : sizeDp + 18);
        LayoutParams lp = new LayoutParams(s, s);
        lp.setMargins(px(14), px(4), px(14), px(4));
        b.setLayoutParams(lp);
        return b;
    }

    // ================================================================ THỜI TIẾT

    private View buildWeather() {
        Context c = getContext();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        String city = Weather.city(c);
        if (city.isEmpty()) {
            col.addView(note("Xem thời tiết theo thành phố bạn nhập — không dùng định vị."));
            col.addView(input("Tên thành phố, vd Hà Nội", s -> {
                if (s.trim().isEmpty()) return;
                Weather.setCity(c, s);
                Weather.refresh(c, true, this::weatherDone);
                rebuild();
            }));
            return col;
        }
        Weather.Data d = Weather.get(c);
        Weather.refresh(c, false, this::weatherDone);
        if (d == null) {
            if (Weather.loading()) {
                col.addView(note("Đang tải thời tiết " + city + "…"));
            } else {
                col.addView(note(Weather.error != null ? Weather.error : "Chưa có dữ liệu"));
                LinearLayout r = new LinearLayout(c);
                r.setGravity(Gravity.CENTER);
                r.addView(chip("Thử lại", 0x33FFFFFF, () -> {
                    Weather.refresh(c, true, this::weatherDone);
                    rebuild();
                }));
                r.addView(chip("Đổi thành phố", 0x33FFFFFF, () -> {
                    Weather.setCity(c, "");
                    rebuild();
                }));
                col.addView(r);
            }
            return col;
        }
        // hiện tại
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(GlassUi.text(c, Weather.glyph(d.code, d.day), 40, Color.WHITE, false));
        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(VERTICAL);
        mid.setPadding(px(10), 0, 0, 0);
        TextView temp = GlassUi.text(c, Math.round(d.temp) + "°", 38, Color.WHITE, false);
        temp.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        mid.addView(temp);
        mid.addView(GlassUi.text(c, Weather.describe(d.code), 13, 0xFFD1D1D6, true));
        top.addView(mid, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout right = new LinearLayout(c);
        right.setOrientation(VERTICAL);
        right.setGravity(Gravity.END);
        TextView place = GlassUi.text(c, d.place, 14, Color.WHITE, true);
        place.setOnClickListener(v -> {   // chạm tên thành phố để đổi
            Weather.setCity(c, "");
            rebuild();
        });
        right.addView(place);
        right.addView(GlassUi.text(c, "C " + Math.round(d.dMax[0]) + "°  T " + Math.round(d.dMin[0]) + "°", 12.5f, 0xFFA1A1A6, false));
        right.addView(GlassUi.text(c, "chạm tên để đổi", 10.5f, 0xFF6E6E73, false));
        top.addView(right);
        col.addView(top);

        // 12 giờ tới
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout hours = new LinearLayout(c);
        for (int i = 0; i < 12; i++) {
            LinearLayout h = new LinearLayout(c);
            h.setOrientation(VERTICAL);
            h.setGravity(Gravity.CENTER_HORIZONTAL);
            h.setPadding(px(7), px(6), px(7), px(6));
            h.addView(GlassUi.text(c, i == 0 ? "Giờ" : d.hHour[i] + "h", 11.5f, 0xFFA1A1A6, true));
            h.addView(GlassUi.text(c, Weather.glyph(d.hCode[i], d.hDay[i]), 18, Color.WHITE, false));
            h.addView(GlassUi.text(c, Math.round(d.hTemp[i]) + "°", 13, Color.WHITE, true));
            h.addView(GlassUi.text(c, d.hProb[i] >= 20 ? d.hProb[i] + "%" : " ", 10.5f, 0xFF64B5FF, true));
            hours.addView(h);
        }
        hs.addView(hours);
        // HorizontalScrollView trong bảng vuốt trang: kéo ngang ở đây là cuộn giờ, không đổi trang
        hs.setOnTouchListener((v, e) -> {
            v.getParent().requestDisallowInterceptTouchEvent(e.getActionMasked() != MotionEvent.ACTION_UP);
            return false;
        });
        hs.setBackground(tileBg(18));
        LayoutParams hlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = px(10);
        col.addView(hs, hlp);

        // 8 ô chỉ số
        GridLayout g = new GridLayout(c);
        g.setColumnCount(4);
        stat(g, "💧", "Độ ẩm", d.humidity + "%");
        stat(g, "💨", "Gió", String.format(Locale.US, "%.1f m/s", d.wind));
        stat(g, "🧭", "Hướng", Weather.windName(d.windDir));
        stat(g, "☀️", "UV", String.valueOf(Math.round(d.uv)));
        stat(g, "🌡️", "Cảm giác", Math.round(d.feels) + "°");
        stat(g, "🌧️", "Mưa", String.format(Locale.US, "%.1f mm", d.precip));
        stat(g, "🌅", "Mọc", d.sunrise);
        stat(g, "🌇", "Lặn", d.sunset);
        LayoutParams glp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = px(6);
        col.addView(g, glp);

        // 7 ngày
        float lo = 99, hi = -99;
        for (int i = 0; i < 7; i++) {
            lo = Math.min(lo, d.dMin[i]);
            hi = Math.max(hi, d.dMax[i]);
        }
        LinearLayout days = new LinearLayout(c);
        days.setOrientation(VERTICAL);
        days.setBackground(tileBg(18));
        days.setPadding(px(12), px(6), px(12), px(6));
        for (int i = 0; i < 7; i++) {
            if (d.dName[i] == null) continue;
            LinearLayout r = new LinearLayout(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, px(4), 0, px(4));
            r.addView(GlassUi.text(c, d.dName[i], 13, Color.WHITE, true), new LayoutParams(px(40), ViewGroup.LayoutParams.WRAP_CONTENT));
            r.addView(GlassUi.text(c, Weather.glyph(d.dCode[i], true), 16, Color.WHITE, false), new LayoutParams(px(30), ViewGroup.LayoutParams.WRAP_CONTENT));
            r.addView(GlassUi.text(c, d.dProb[i] >= 20 ? d.dProb[i] + "%" : "", 11, 0xFF64B5FF, true), new LayoutParams(px(36), ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView mn = GlassUi.text(c, Math.round(d.dMin[i]) + "°", 13, 0xFFA1A1A6, false);
            mn.setGravity(Gravity.END);
            r.addView(mn, new LayoutParams(px(32), ViewGroup.LayoutParams.WRAP_CONTENT));
            r.addView(new RangeBar(c, lo, hi, d.dMin[i], d.dMax[i], i == 0 ? d.temp : Float.NaN), new LayoutParams(0, px(14), 1f));
            r.addView(GlassUi.text(c, Math.round(d.dMax[i]) + "°", 13, Color.WHITE, true), new LayoutParams(px(32), ViewGroup.LayoutParams.WRAP_CONTENT));
            days.addView(r);
        }
        LayoutParams dlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = px(8);
        col.addView(days, dlp);
        return col;
    }

    private void weatherDone() {
        if (page == P_WEATHER) rebuild();
        else cache[P_WEATHER] = null;   // dữ liệu mới: lần sau mở trang thì dựng lại
    }

    private void stat(GridLayout g, String icon, String name, String value) {
        Context c = getContext();
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(VERTICAL);
        t.setPadding(px(8), px(8), px(6), px(8));
        t.setBackground(tileBg(14));
        TextView lb = GlassUi.text(c, name, 10.5f, 0xFF98989F, true);
        lb.setSingleLine(true);
        t.addView(lb);
        TextView v = GlassUi.text(c, icon + " " + value, 13.5f, Color.WHITE, true);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(v);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.setMargins(px(3), px(3), px(3), px(3));
        g.addView(t, lp);
    }

    /** Dải nhiệt độ ngày (thấp → cao) trên thang cả tuần; chấm trắng = nhiệt độ hiện tại. */
    private final class RangeBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float lo, hi, a, b, now;

        RangeBar(Context c, float lo, float hi, float a, float b, float now) {
            super(c);
            this.lo = lo;
            this.hi = hi;
            this.a = a;
            this.b = b;
            this.now = now;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth() - 12 * dp, x0 = 6 * dp, cy = getHeight() / 2f, h = 4 * dp, span = Math.max(1f, hi - lo);
            p.setShader(null);
            p.setColor(0x26FFFFFF);
            c.drawRoundRect(x0, cy - h / 2, x0 + w, cy + h / 2, h / 2, h / 2, p);
            float l = x0 + w * (a - lo) / span, r = x0 + w * (b - lo) / span;
            p.setShader(new android.graphics.LinearGradient(x0, 0, x0 + w, 0, 0xFF64D2FF, 0xFFFF9F0A,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(l, cy - h / 2, Math.max(l + h, r), cy + h / 2, h / 2, h / 2, p);
            p.setShader(null);
            if (!Float.isNaN(now)) {
                p.setColor(Color.WHITE);
                c.drawCircle(x0 + w * Math.max(0f, Math.min(1f, (now - lo) / span)), cy, 3.5f * dp, p);
            }
        }
    }

    // ================================================================ HẸN GIỜ / POMODORO / BẤM GIỜ

    private View buildTimer() {
        Context c = getContext();
        if (timerMode < 0) timerMode = host.pomoPhase() >= 0 ? 1 : host.stopwatchRunning() ? 2 : 0;
        final int mode = timerMode;
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout seg = GlassUi.segmented(c, new String[]{"Hẹn giờ", "Pomodoro", "Bấm giờ"}, mode, i -> {
            timerMode = i;
            rebuild();
        });
        col.addView(seg);

        PanelWidgets.RingSource src;
        if (mode == 0) {
            src = new PanelWidgets.RingSource() {
                public float progress() {
                    long r = host.timerRemaining(), t = host.timerTotal();
                    return r > 0 && host.pomoPhase() < 0 && t > 0 ? 1f - r / (float) t : -1f;
                }

                public String big() {
                    long r = host.timerRemaining();
                    return r > 0 && host.pomoPhase() < 0 ? fmt(r) : "0:00";
                }

                public String small() {
                    return host.timerRemaining() > 0 && host.pomoPhase() < 0 ? "Hẹn giờ" : "Chọn thời gian";
                }

                public int color() {
                    return 0xFFFF9F0A;
                }

                public boolean running() {
                    return host.timerRemaining() > 0;
                }
            };
        } else if (mode == 1) {
            src = new PanelWidgets.RingSource() {
                public float progress() {
                    long r = host.timerRemaining(), t = host.timerTotal();
                    return host.pomoPhase() >= 0 && t > 0 ? 1f - r / (float) t : -1f;
                }

                public String big() {
                    return host.pomoPhase() >= 0 ? fmt(host.timerRemaining()) : "25:00";
                }

                public String small() {
                    int ph = host.pomoPhase();
                    return ph == 0 ? "Tập trung · " + host.pomoRound() + "/4" : ph == 1 ? "Nghỉ ngắn" : ph == 2 ? "Nghỉ dài" : "25 · 5 · 15 phút";
                }

                public int color() {
                    return host.pomoPhase() == 0 ? 0xFFFF6B5B : 0xFF30D158;
                }

                public boolean running() {
                    return host.pomoPhase() >= 0;
                }
            };
        } else {
            src = new PanelWidgets.RingSource() {
                public float progress() {
                    long e = host.stopwatchElapsed();
                    return e > 0 ? (e % 60_000) / 60_000f : -1f;
                }

                public String big() {
                    long e = host.stopwatchElapsed();
                    return String.format(Locale.US, "%d:%02d.%d", e / 60_000, (e / 1000) % 60, (e / 100) % 10);
                }

                public String small() {
                    return host.stopwatchRunning() ? "Đang chạy" : host.stopwatchElapsed() > 0 ? "Tạm dừng" : "Bấm giờ";
                }

                public int color() {
                    return 0xFF64D2FF;
                }

                public boolean running() {
                    return host.stopwatchRunning();
                }
            };
        }
        PanelWidgets.RingView ring = new PanelWidgets.RingView(c, src);
        LayoutParams rlp = new LayoutParams(px(132), px(132));
        rlp.topMargin = px(12);
        col.addView(ring, rlp);

        final boolean[] state = new boolean[2];
        if (mode == 0) {
            boolean running = host.timerRemaining() > 0 && host.pomoPhase() < 0;
            state[0] = running;
            if (running) {
                LinearLayout row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER);
                row.addView(chip("+1 phút", 0x33FFFFFF, () -> {
                    host.addTimer(60_000);
                    ring.poke();
                }));
                row.addView(chip("Huỷ", 0xFF5A1D1D, () -> {
                    host.cancelTimer();
                    rebuild();
                }));
                col.addView(row);
            } else {
                GridLayout g = new GridLayout(c);
                g.setColumnCount(4);
                int[] mins = {1, 3, 5, 10, 15, 25, 45, 60};
                for (int mm : mins) {
                    View ch = chip(mm == 60 ? "1 giờ" : mm + " phút", 0x26FFFFFF, () -> {
                        host.startTimer(mm * 60_000L);
                        rebuild();
                    });
                    GridLayout.LayoutParams glp = new GridLayout.LayoutParams(
                            GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
                    glp.width = 0;
                    glp.setMargins(px(3), px(3), px(3), px(3));
                    ch.setLayoutParams(glp);
                    ch.setPadding(px(2), px(10), px(2), px(10));   // 4 cột hẹp: bớt lề để "10 phút" không bị cắt
                    g.addView(ch);
                }
                col.addView(g, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            pageRefresh = () -> {
                if ((host.timerRemaining() > 0 && host.pomoPhase() < 0) != state[0]) rebuild();
            };
        } else if (mode == 1) {
            boolean on = host.pomoPhase() >= 0;
            state[0] = on;
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER);
            if (on) {
                row.addView(chip("Bỏ qua", 0x33FFFFFF, () -> {
                    host.skipPomodoro();
                    ring.poke();
                }));
                row.addView(chip("Dừng", 0xFF5A1D1D, () -> {
                    host.cancelTimer();
                    rebuild();
                }));
            } else {
                row.addView(chip("Bắt đầu tập trung", 0xFFB23A2E, () -> {
                    host.startPomodoro();
                    rebuild();
                }));
            }
            col.addView(row);
            if (!on) col.addView(note("4 phiên tập trung 25 phút, nghỉ 5 phút giữa phiên, nghỉ dài 15 phút sau phiên 4. Đảo tự chuyển phiên."));
            pageRefresh = () -> {
                if ((host.pomoPhase() >= 0) != state[0]) rebuild();
                else ring.poke();
            };
        } else {
            state[0] = host.stopwatchRunning();
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER);
            row.addView(chip(state[0] ? "Tạm dừng" : host.stopwatchElapsed() > 0 ? "Tiếp tục" : "Bắt đầu",
                    state[0] ? 0x33FFFFFF : 0xFF1F6F3A, () -> {
                        host.stopwatchToggle();
                        rebuild();
                    }));
            if (host.stopwatchElapsed() > 0) row.addView(chip("Đặt lại", 0x33FFFFFF, () -> {
                host.stopwatchReset();
                rebuild();
            }));
            col.addView(row);
            pageRefresh = () -> {
                if (host.stopwatchRunning() != state[0]) rebuild();
            };
        }
        return col;
    }

    // ================================================================ GHI CHÚ

    private View buildNotes() {
        Context c = getContext();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        col.addView(input("Ghi chú nhanh… (Enter để lưu)", s -> {
            Store.addNote(c, s);
            rebuild();
        }));
        List<Store.Item> notes = Store.notes(c);
        if (notes.isEmpty()) col.addView(note("Chưa có ghi chú. Gõ ở trên rồi bấm Enter để lưu."));
        int n = 0;
        for (Store.Item it : notes) {
            if (n++ >= 40) break;
            col.addView(listRow(it.text, ago(it.time), 3, () -> copy(it.text), () -> {
                Store.deleteNote(c, it.id);
                rebuild();
            }));
        }
        return col;
    }

    // ================================================================ BỘ NHỚ TẠM

    private View buildClips() {
        Context c = getContext();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        List<Store.Item> clips = Store.clips(c);
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(GlassUi.text(c, clips.size() + "/" + Store.MAX_CLIPS + " mục · chạm để chép lại", 12, 0xFF98989F, false),
                new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!clips.isEmpty()) head.addView(chip("Xoá hết", 0x33FFFFFF, () -> {
            Store.clearClips(c);
            rebuild();
        }));
        col.addView(head);
        if (clips.isEmpty()) {
            col.addView(note("Chữ bạn sao chép ở mọi app sẽ được lưu ở đây (cần bật Trợ năng). "
                    + "Mật khẩu, mã OTP được bỏ qua."));
        }
        for (Store.Item it : clips) {
            col.addView(listRow(it.text, ago(it.time), 2, () -> copy(it.text), () -> {
                Store.deleteClip(c, it.id);
                rebuild();
            }));
        }
        return col;
    }

    // ================================================================ NHẮC NHỞ

    private View buildReminders() {
        Context c = getContext();
        final long builtAt = android.os.SystemClock.elapsedRealtime();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        TextView err = GlassUi.text(c, "", 12, 0xFFFF6B5B, false);
        col.addView(input("vd: họp 15:00 · mai 9h gọi mẹ · 30 phút nữa uống nước", s -> {
            Store.Item it = Store.addReminder(c, s);
            if (it == null) {
                err.setText("Chưa hiểu thời gian. Thử: \"15:30 họp\", \"mai 8h\", \"20 phút nữa\", \"25/12 9:00\".");
                err.setVisibility(VISIBLE);
            } else {
                rebuild();
            }
        }));
        err.setVisibility(GONE);
        err.setPadding(px(4), px(2), 0, px(4));
        col.addView(err);
        android.app.AlarmManager am = c.getSystemService(android.app.AlarmManager.class);
        if (android.os.Build.VERSION.SDK_INT >= 31 && am != null && !am.canScheduleExactAlarms()) {
            LinearLayout r = new LinearLayout(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(GlassUi.text(c, "Nhắc có thể trễ tới 1 phút", 12, 0xFF98989F, false),
                    new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r.addView(chip("Cho phép đúng giờ", 0xFF0A84FF, () -> {
                host.closePanel();
                try {
                    c.startActivity(new android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            android.net.Uri.parse("package:" + c.getPackageName())).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException ignored) {
                    // máy không có trang này
                }
            }));
            col.addView(r);
        }
        List<Store.Item> list = Store.reminders(c);
        if (list.isEmpty()) col.addView(note("Chưa có nhắc nhở. Tới giờ đảo sẽ hiện tên việc, rung và gửi thông báo."));
        for (Store.Item it : list) {
            boolean past = it.time <= System.currentTimeMillis();
            col.addView(listRow(it.text, Store.whenLabel(it.time) + " · " + Store.inLabel(it.time), 2,
                    null, () -> {
                        Store.deleteReminder(c, it.id);
                        rebuild();
                    }, past ? 0xFF6E6E73 : Color.WHITE));
        }
        pageRefresh = () -> {
            // cập nhật "còn N phút" mỗi 10 s theo đồng hồ thật (KHÔNG theo bộ đếm nhịp: gọi lại ngay sau khi
            // dựng thì bộ đếm chưa đổi → dựng lại vô tận → crash, xem CHANGELOG 1.7)
            if (android.os.SystemClock.elapsedRealtime() - builtAt >= 10_000) rebuild();
        };
        return col;
    }

    // ================================================================ ỨNG DỤNG

    private View buildApps() {
        Context c = getContext();
        GridLayout g = new GridLayout(c);
        g.setColumnCount(5);
        for (ShareTargets.Target t : host.quickApps()) g.addView(appCell(t.icon, t.label, () -> host.launch(t), false));
        g.addView(appCell(null, "Thêm", host::addQuickApps, true));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(g, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // vào app ngân hàng (vd MB Bank) đòi tắt Trợ năng: tắt 5 phút rồi tự bật lại
        col.addView(chip("Tắt Trợ năng 5 phút (app ngân hàng)", 0xFF3A2A10, host::pauseAccessibility));
        return col;
    }

    private View appCell(android.graphics.drawable.Drawable icon, CharSequence label, Runnable action, boolean plus) {
        Context c = getContext();
        LinearLayout cell = new LinearLayout(c);
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, px(4), 0, px(8));
        int s = px(46);
        if (plus) {
            TextView p = GlassUi.text(c, "+", 24, Color.WHITE, false);
            p.setGravity(Gravity.CENTER);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(0x26FFFFFF);
            p.setBackground(d);
            cell.addView(p, new LayoutParams(s, s));
        } else {
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(icon);
            cell.addView(iv, new LayoutParams(s, s));
        }
        TextView l = GlassUi.text(c, label.toString(), 11, 0xFFE5E5EA, false);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        l.setGravity(Gravity.CENTER);
        l.setMaxWidth(px(62));
        LayoutParams llp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = px(5);
        cell.addView(l, llp);
        cell.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(70)
                    .withEndAction(() -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        action.run();
                    }).start();
        });
        GridLayout.LayoutParams glp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        glp.width = 0;
        cell.setLayoutParams(glp);
        return cell;
    }

    // ================================================================ NHÀ (điều khiển đèn HomeGlass)

    private View buildHome() {
        Context c = getContext();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        HomeLink.devicesListener = () -> {                      // ESP báo trạng thái mới: vẽ lại
            if (page == P_HOME && isAttachedToWindow()) rebuild();
            else cache[P_HOME] = null;
        };
        if (HomeLink.status() != HomeLink.ST_ON) {
            col.addView(note(HomeLink.statusText()));
            return col;
        }
        java.util.List<HomeLink.Device> list = HomeLink.devices();
        if (list.isEmpty()) {
            col.addView(note("Đang chờ danh sách thiết bị từ nhà…"));
            return col;
        }
        String room = null;
        GridLayout g = null;
        for (HomeLink.Device d : list) {
            if (!d.room.equals(room)) {
                room = d.room;
                TextView h = GlassUi.text(c, room, 12, 0xFF98989F, true);
                h.setPadding(px(4), px(8), 0, px(2));
                col.addView(h);
                g = new GridLayout(c);
                g.setColumnCount(3);
                col.addView(g, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            g.addView(deviceTile(d));
        }
        return col;
    }

    /** Ô thiết bị: vàng = đang bật, kính = tắt, mờ + "…" = chờ ESP xác nhận, đỏ nhạt = không phản hồi. */
    private View deviceTile(HomeLink.Device d) {
        Context c = getContext();
        boolean pending = d.pendingUntil > android.os.SystemClock.elapsedRealtime();
        boolean on = Boolean.TRUE.equals(d.on);
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(VERTICAL);
        t.setPadding(px(10), px(10), px(8), px(10));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                on ? new int[]{0xFFFFD60A, 0xFFFF9F0A} : d.noReply ? new int[]{0x55FF453A, 0x33FF453A} : new int[]{0x1EFFFFFF, 0x0CFFFFFF});
        bg.setCornerRadius(16 * dp);
        bg.setStroke(Math.max(1, (int) dp), on ? 0x00000000 : 0x22FFFFFF);
        t.setBackground(bg);
        t.setAlpha(pending ? 0.6f : 1f);
        t.addView(GlassUi.text(c, on ? "💡" : "○", 18, on ? 0xFF3A2A00 : Color.WHITE, false));
        TextView n = GlassUi.text(c, d.name, 12.5f, on ? 0xFF2A1E00 : Color.WHITE, true);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(n);
        String st = pending ? "…" : d.noReply ? "Không phản hồi" : d.on == null ? "Chưa rõ" : on ? "Đang bật" : "Đang tắt";
        t.addView(GlassUi.text(c, st, 10.5f, on ? 0xFF5A4300 : 0xFF98989F, false));
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(200)
                            .setInterpolator(new OvershootInterpolator(2f)).start()).start();
            if (!HomeLink.toggle(d.key, !on)) {
                d.noReply = true;
                rebuild();
            }
        });
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.setMargins(px(3), px(3), px(3), px(3));
        t.setLayoutParams(lp);
        return t;
    }

    @Override
    protected void onDetachedFromWindow() {
        if (HomeLink.devicesListener != null) HomeLink.devicesListener = null;
        super.onDetachedFromWindow();
    }

    // ================================================================ HỆ THỐNG

    private View buildSystem() {
        Context c = getContext();
        GridLayout g = new GridLayout(c);
        g.setColumnCount(2);
        TextView[] big = new TextView[4], sub = new TextView[4];
        Bar[] bars = new Bar[4];
        String[] names = {"🔋 Pin", "🧠 RAM", "💾 Bộ nhớ", "⏱ Bật máy"};
        for (int i = 0; i < 4; i++) {
            LinearLayout t = new LinearLayout(c);
            t.setOrientation(VERTICAL);
            t.setPadding(px(12), px(10), px(12), px(10));
            t.setBackground(tileBg(18));
            t.addView(GlassUi.text(c, names[i], 11.5f, 0xFF98989F, true));
            big[i] = GlassUi.text(c, "", 20, Color.WHITE, true);
            t.addView(big[i]);
            sub[i] = GlassUi.text(c, "", 11.5f, 0xFFA1A1A6, false);
            t.addView(sub[i]);
            bars[i] = new Bar(c, i == 0 ? 0xFF30D158 : i == 1 ? 0xFFBF5AF2 : i == 2 ? 0xFF0A84FF : 0xFFFF9F0A);
            LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(6));
            blp.topMargin = px(6);
            t.addView(bars[i], blp);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(px(3), px(3), px(3), px(3));
            g.addView(t, lp);
        }
        Runnable upd = () -> {
            android.content.Intent bi = c.registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int lv = bi.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, 0), sc = bi.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
                int st = bi.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, 0);
                float temp = bi.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
                int pct = Math.round(lv * 100f / Math.max(1, sc));
                big[0].setText(pct + "%");
                boolean ch = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL;
                sub[0].setText((ch ? "Đang sạc · " : "") + String.format(Locale.US, "%.1f°C", temp));
                bars[0].set(pct / 100f);
            }
            android.app.ActivityManager am = c.getSystemService(android.app.ActivityManager.class);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            float tot = mi.totalMem / 1e9f, used = (mi.totalMem - mi.availMem) / 1e9f;
            big[1].setText(String.format(Locale.US, "%.1f GB", used));
            sub[1].setText(String.format(Locale.US, "đang dùng / %.0f GB", tot));
            bars[1].set(used / Math.max(0.1f, tot));
            android.os.StatFs fs = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
            float ftot = fs.getTotalBytes() / 1e9f, free = fs.getAvailableBytes() / 1e9f;
            big[2].setText(String.format(Locale.US, "%.0f GB", free));
            sub[2].setText(String.format(Locale.US, "trống / %.0f GB", ftot));
            bars[2].set(1f - free / Math.max(1f, ftot));
            long up = android.os.SystemClock.elapsedRealtime() / 60_000;
            big[3].setText(up >= 1440 ? (up / 1440) + " ngày" : (up / 60) + " giờ");
            sub[3].setText(up >= 1440 ? (up % 1440) / 60 + " giờ " + up % 60 + " phút" : up % 60 + " phút");
            bars[3].set(Math.min(1f, up / (7f * 1440)));
        };
        upd.run();
        pageRefresh = () -> {
            if (tick % 4 == 0) upd.run();   // ~2 s
        };
        return g;
    }

    private final class Bar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private float v, shown = -1;

        Bar(Context c, int color) {
            super(c);
            this.color = color;
        }

        void set(float f) {
            v = Math.max(0f, Math.min(1f, f));
            if (shown < 0) shown = 0;
            ValueAnimator a = ValueAnimator.ofFloat(shown, v);
            a.setDuration(600);
            a.setInterpolator(easeOut);
            a.addUpdateListener(x -> {
                shown = (float) x.getAnimatedValue();
                invalidate();
            });
            a.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            p.setColor(0x26FFFFFF);
            c.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
            p.setColor(color);
            c.drawRoundRect(0, 0, Math.max(h, w * shown), h, h / 2, h / 2, p);
        }
    }

    // ================================================================ khối dùng chung

    GradientDrawable tileBg(float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x1EFFFFFF, 0x0CFFFFFF});
        d.setCornerRadius(radiusDp * dp);
        d.setStroke(Math.max(1, (int) dp), 0x22FFFFFF);
        return d;
    }

    private TextView chip(String text, int color, Runnable action) {
        TextView t = GlassUi.text(getContext(), text, 13.5f, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(px(14), px(10), px(14), px(10));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(18 * dp);
        d.setColor(color);
        t.setBackground(d);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(px(5), px(10), px(5), 0);
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(70)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(160)
                            .setInterpolator(new OvershootInterpolator(2f)).start()).start();
            action.run();
        });
        return t;
    }

    private TextView note(String s) {
        TextView t = GlassUi.text(getContext(), s, 12.5f, 0xFF98989F, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(8), px(10), px(8), px(10));
        return t;
    }

    private TextView small() {
        TextView t = GlassUi.text(getContext(), "", 11, 0xFF8E8E93, false);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private View hint(String msg, String button, Runnable action) {
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = GlassUi.text(getContext(), msg, 14, 0xFFAEAEB2, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, px(6), 0, px(6));
        col.addView(t);
        if (button != null) col.addView(chip(button, 0xFF0A84FF, action));
        return col;
    }

    private View listRow(String text, String meta, int lines, Runnable onTap, Runnable onDelete) {
        return listRow(text, meta, lines, onTap, onDelete, Color.WHITE);
    }

    /** Hàng danh sách kiểu ô kính: chữ + dòng phụ, nút ✕ bên phải; chạm = onTap (chép). */
    private View listRow(String text, String meta, int lines, Runnable onTap, Runnable onDelete, int color) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(tileBg(16));
        r.setPadding(px(12), px(8), px(4), px(8));
        LinearLayout tx = new LinearLayout(c);
        tx.setOrientation(VERTICAL);
        TextView t = GlassUi.text(c, text, 14, color, false);
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(t);
        TextView m = GlassUi.text(c, meta, 11, 0xFF6E6E73, false);
        tx.addView(m);
        r.addView(tx, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView del = GlassUi.text(c, "✕", 14, 0xFF8E8E93, true);
        del.setGravity(Gravity.CENTER);
        del.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            // trượt ra phải rồi xoá
            r.animate().translationX(r.getWidth() * 0.6f).alpha(0f).setDuration(200).withEndAction(onDelete).start();
        });
        r.addView(del, new LayoutParams(px(40), px(40)));
        if (onTap != null) {
            r.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                onTap.run();
                m.setText("✓ Đã chép");
                m.setTextColor(0xFF30D158);
                v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70)
                        .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()).start();
            });
        }
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(6);
        r.setLayoutParams(lp);
        return r;
    }

    private void copy(String s) {
        host.copyText(s);
    }

    /** Ô nhập kiểu kính: chạm vào thì cửa sổ bảng mới nhận bàn phím; Enter = gửi. */
    private View input(String hint, Consumer<String> submit) {
        Context c = getContext();
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(0xFF6E6E73);
        e.setTextColor(Color.WHITE);
        e.setTextSize(14);
        e.setSingleLine(true);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setPadding(px(14), px(11), px(14), px(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(16 * dp);
        bg.setColor(0x1FFFFFFF);
        bg.setStroke(Math.max(1, (int) dp), 0x2EFFFFFF);
        e.setBackground(bg);
        e.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_UP && !typing) startTyping(e);
            return false;
        });
        e.setOnEditorActionListener((v, id, ev) -> {
            String s = e.getText().toString();
            if (!s.trim().isEmpty()) {
                e.setText("");
                stopTyping();
                submit.accept(s);
            } else {
                stopTyping();
            }
            return true;
        });
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px(4);
        e.setLayoutParams(lp);
        return e;
    }

    private EditText typingField;

    private void startTyping(EditText e) {
        typing = true;
        typingField = e;
        host.setPanelFocusable(true);
        e.postDelayed(() -> {
            e.requestFocus();
            InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
        }, 120);
    }

    void stopTyping() {
        if (!typing) return;
        typing = false;
        InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
        if (imm != null && typingField != null) imm.hideSoftInputFromWindow(typingField.getWindowToken(), 0);
        if (typingField != null) typingField.clearFocus();
        typingField = null;
        host.setPanelFocusable(false);
    }

    static String fmt(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
                : String.format(Locale.US, "%d:%02d", m, sec);
    }

    static String ago(long t) {
        long d = (System.currentTimeMillis() - t) / 60_000;
        if (d < 1) return "vừa xong";
        if (d < 60) return d + " phút trước";
        if (d < 1440) return d / 60 + " giờ trước";
        return new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date(t));
    }
}
