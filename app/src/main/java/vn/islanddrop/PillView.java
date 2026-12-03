package vn.islanddrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

import java.util.Random;

/**
 * Viên đảo thu gọn — chuyển 1:1 từ Atoll (Dynamic Island cho Windows), theo thông số đọc trong code:
 *  - thân: viên thuốc đen, bán kính = cao/2, viền trên trắng mờ #24FFFFFF → #06FFFFFF (0..70% chiều cao);
 *  - bóng: đen, blur 34, lệch (0, +6), độ mờ 0.38, chỉ ngoài viên thuốc; bài mới: bóng loé màu ảnh bìa 1.3s;
 *  - aura "aurora" #5B8CFF/#A066FF/#3DE1FF (nhân vật cua: cam Claude) trượt 1 chu kỳ = w/2 mỗi 4s,
 *    dâng từ mép dưới (0 tới 50%, α .44 ở 85%, α .69 ở mép), thở 0.45↔0.9 (3s mỗi chiều), viền dưới α .55;
 *  - bề ngang: lò xo k 380 / c 24; chạm: nhún về 96% (k 520 / c 18), mỗi lần đổi trạng thái "đẩy" −160/−100;
 *  - nhạc: mép dưới phồng một bọng đi lang thang (bump = 5.5·level), 4 vạch sóng 3×16 dao động
 *    0.25↔1 với chu kỳ ngẫu nhiên 280–560 ms, màu chủ đạo của ảnh bìa;
 *  - hẹn giờ: vòng 22 dp (nền #38FFFFFF, cung #30D158, nét 2.5, từ 12 giờ theo chiều kim đồng hồ);
 *  - vào lại sau khi đóng bảng: trễ 90 ms, mờ→rõ 350 ms, phóng 0.9→1 trong 600 ms (ease 0.16,1,0.3,1).
 * Điện thoại có lỗ camera giữa viên thuốc nên chữ giữa của Atoll được dời sang bên phải.
 *
 * Cửa sổ chứa view này KHÔNG nhận chạm; chạm đi qua một cửa sổ cảm ứng nhỏ (handleTouch).
 */
final class PillView extends View implements Choreographer.FrameCallback {

    interface Listener {
        void onTap();

        void onSwipeDown();

        void onSwipeHorizontal(int dir);

        /** Bề ngang viên thuốc (px) thay đổi: để chỉnh cửa sổ cảm ứng cho khớp. */
        void onPillWidth(int px);

        /** Chạm ảnh bìa / cột sóng khi đang có nhạc: mở app nhạc. */
        default void onOpenMedia() {}
    }

    static final int K_IDLE = 0, K_MEDIA = 1, K_TIMER = 2, K_CHARGE = 3, K_EVENT = 4;
    static final int GREEN = 0xFF30D158;

    private static final float PILL_H = 34f;          // dp (Atoll 36; nhỏ hơn chút cho vừa thanh trạng thái)
    private static final float LYRIC_H = 22f;         // dp: dòng karaoke thêm bên dưới
    private static final float MAX_W = 276f;          // dp: rộng nhất khi hiện lời / nhắc nhở
    private static final float TOP = 2f;               // dp từ mép trên cửa sổ
    private static final float SIDE = 24f;             // dp lề hai bên cho bóng
    // bề ngang gốc (dp); cộng thêm "Độ rộng đảo" trong cài đặt (mặc định -16)
    // (không còn đồng hồ bên phải → rảnh / nhạc gọn hơn trước 28 dp)
    private static final float IDLE_W = 156f, MEDIA_W = 184f, TIMER_W = 192f;
    private float extraW = -16f;
    private boolean showShadow = true;
    private String auraId = "aurora";

    static final java.util.Map<String, int[]> AURAS = new java.util.LinkedHashMap<>();

    static {
        AURAS.put("none", null);
        AURAS.put("aurora", new int[]{0xFF5B8CFF, 0xFFA066FF, 0xFF3DE1FF});
        AURAS.put("sunset", new int[]{0xFFFF6B6B, 0xFFFFB347, 0xFFFF5E9C});
        AURAS.put("ocean", new int[]{0xFF00C6FF, 0xFF0072FF, 0xFF00E0B0});
        AURAS.put("neon", new int[]{0xFF39FF14, 0xFF00F0FF, 0xFFFF00E5});
        AURAS.put("frost", new int[]{0xFFFFFFFF, 0xFF8E8E93, 0xFFD1D1D6});
    }

    /** Đọc cài đặt và áp dụng ngay (gọi lại mỗi khi người dùng đổi trong app). */
    void applySettings() {
        Context c = getContext();
        extraW = IslandSettings.widthExtra(c);
        showShadow = IslandSettings.shadow(c);
        auraId = IslandSettings.aura(c);
        Themes.Theme nt = Themes.get(IslandSettings.theme(c));
        liquidOn = IslandSettings.liquidWaves(c);
        if (nt != theme) {
            theme = nt;
            seasons = nt.scene != Themes.SCENE_NONE ? new Seasons(nt.scene) : null;
            if (themeApplied) {
                kickWave(4f);        // đổi theme: Kick(4) + loé màu nhấn như Atoll
                glowT = 0f;
                glowColor = nt.accent;
            }
        }
        themeApplied = true;
        lyricsPillOn = IslandSettings.lyrics(c) && IslandSettings.lyricsPill(c);
        powerMode = IslandSettings.power(c);
        musicWavesOn = IslandSettings.musicWaves(c);
        reactiveOn = IslandSettings.reactive(c);
        waveK = Math.max(10, Math.min(100, IslandSettings.waveStrength(c))) / 60f;
        boolean bouncy = IslandSettings.bouncy(c);
        float k = IslandSettings.fast(c) ? 1.65f : 1f;
        // Atoll MorphSprings: bề ngang k 380 / c 24 (ζ ≈ 0.62); tắt Spring bounce → giảm chấn tới hạn
        width.configure(380f * k, bouncy ? 24f / (2f * (float) Math.sqrt(380f)) : 1f);
        heightS.configure(300f * k, bouncy ? 22f / (2f * (float) Math.sqrt(300f)) : 1f);   // Atoll H spring k300/c22
        press.configure(520f * k, bouncy ? 18f / (2f * (float) Math.sqrt(520f)) : 1f);
        applyAura();
        width.target = baseWidth(kind) * dp;
        shaderW = -1;
        reportWidth();
        kick();
    }

    private float baseWidth(int k) {
        float b = k == K_MEDIA ? MEDIA_W : k == K_IDLE ? IDLE_W : TIMER_W;
        b = Math.max(120f, b + extraW);
        if (k == K_EVENT) b = Math.max(b, Math.min(MAX_W, eventW / dp + 76f));
        if (k == K_MEDIA && lyricOn) b = Math.max(b, Math.min(MAX_W, lyricW / dp + 40f));
        return b;
    }

    private void applyAura() {
        int[] own = character.aura();
        int[] pal = own != null ? own : AURAS.get(auraId);
        auraOff = pal == null;
        auraColors = pal != null ? pal : Characters.AURORA;
        shaderW = -1;
    }

    private boolean auraOff;

    private final Listener listener;
    private final float dp;
    private final Spring width;
    private final Spring heightS;                      // cao thêm khi hiện dòng karaoke
    private final Spring press = new Spring(100f, 520f, 18f / (2f * (float) Math.sqrt(520f)), 0.15f);
    private final Spring jump = new Spring(0f, 260f, 9f / (2f * (float) Math.sqrt(260f)), 0.05f);

    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint aura = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint auraLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final RectF tmp = new RectF();
    private final Matrix m = new Matrix();
    private final GestureDetector gestures;
    private final Random rng = new Random();
    private final PathInterpolator cssEase = new PathInterpolator(0.25f, 0.1f, 0.25f, 1f);
    private final PathInterpolator contentEase = new PathInterpolator(0.16f, 1f, 0.3f, 1f);

    // trạng thái hiển thị
    private int kind = K_IDLE;
    private Bitmap art;
    private int barColor = GREEN;
    private boolean playing;
    private String label = "";
    private float progress;
    private String trackKey;
    private Characters.Ch character = Characters.get("eyes");
    private int lastEmotion = -1;
    // shader aura/viền được tạo lại chỉ khi kích thước đổi (tiết kiệm RAM, không tạo mới mỗi khung hình)
    private ComposeShader auraShader, auraLineShader;
    private LinearGradient rimShader;
    private float shaderW = -1, shaderL = -1, shaderH = -1;
    private final Matrix auraM = new Matrix();
    private int[] auraColors = Characters.AURORA;

    // hoạt cảnh
    private final Characters.State cs = new Characters.State();
    private float t;
    private float audioLevel, dripPhase;
    private final float[] barPeriod = new float[4], barPhase = new float[4], barScale = {0.4f, 0.4f, 0.4f, 0.4f};
    private float nextBlink = 2f, nextLook = 1f, lookTX, lookTY;
    private float beatTarget;
    private float auraIn;                 // 0→1 trong 700 ms khi aura xuất hiện
    private float glowT = -1f;            // bài mới: bóng loé màu (0..1.3s)
    private int glowColor = GREEN;
    private float enterT = -1f;           // hiệu ứng vào lại sau khi đóng bảng
    private float emotionT = -1f;
    private boolean frameScheduled;
    private long lastNs;
    private int powerMode = 1;          // 0 tiết kiệm, 1 cân bằng, 2 mượt nhất
    private float auraClock;            // thời gian của ánh sáng (đứng yên ở chế độ Tiết kiệm)
    private int lastReportedW = -1;

    PillView(Context c, Listener l) {
        super(c);
        listener = l;
        dp = c.getResources().getDisplayMetrics().density;
        width = new Spring(IDLE_W * dp, 380f, 24f / (2f * (float) Math.sqrt(380f)), 0.15f * dp);
        heightS = new Spring(PILL_H * dp, 300f, 22f / (2f * (float) Math.sqrt(300f)), 0.15f * dp);
        lyricPaint.setTextSize(12.5f * c.getResources().getDisplayMetrics().scaledDensity);
        lyricPaint.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        lyricPaint.setTextAlign(Paint.Align.LEFT);

        body.setColor(Color.BLACK);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(1f * dp);
        auraLine.setStyle(Paint.Style.STROKE);
        auraLine.setStrokeWidth(2f * dp);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        text.setColor(Color.WHITE);
        text.setTextSize(13.5f * c.getResources().getDisplayMetrics().scaledDensity);
        text.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        text.setFontFeatureSettings("tnum");
        for (int i = 0; i < 4; i++) {
            barPeriod[i] = 0.28f + rng.nextFloat() * 0.28f;   // 280–560 ms
            barPhase[i] = rng.nextFloat() * 6.28f;
        }
        setLayerType(LAYER_TYPE_HARDWARE, null);
        cs.greet = 0f;                                         // chào khi vừa hiện
        applySettings();

        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                press.target = 96f;
                kick();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                // như Atoll: chạm trúng nhân vật (±4) thì nhân vật thể hiện cảm xúc, chạm chỗ khác thì mở đảo
                if (touchOnCharacter) emote();
                else if (touchOnMusic) listener.onOpenMedia();
                else listener.onTap();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (Math.abs(vy) > Math.abs(vx)) {
                    if (vy > 0) listener.onSwipeDown();
                } else {
                    listener.onSwipeHorizontal(vx > 0 ? 1 : -1);
                }
                return true;
            }
        });
    }

    // ---------------------------------------------------------------- kích thước cửa sổ

    static int windowWidthPx(Context c) {
        float d = c.getResources().getDisplayMetrics().density;
        return (int) ((MAX_W + 2 * SIDE) * d);
    }

    static int windowHeightPx(Context c) {
        float d = c.getResources().getDisplayMetrics().density;
        return (int) ((TOP + PILL_H + LYRIC_H + 30f) * d);
    }

    static int pillHeightPx(Context c) {
        float d = c.getResources().getDisplayMetrics().density;
        return (int) ((TOP + PILL_H) * d);
    }

    static int topPx(Context c) {
        return 0;
    }

    float pillWidth() {
        return width.value;
    }

    // ---------------------------------------------------------------- trạng thái

    void setCharacter(String id) {
        character = Characters.get(id);
        applyAura();                                 // màu aura đổi: dựng lại shader
        cs.greet = 0f;
        kick();
    }

    /** art cho K_MEDIA; label cho TIMER/CHARGE; progress 0..1 cho vòng hẹn giờ; trackKey để biết bài mới. */
    void setState(int kind, Bitmap art, boolean playing, String label, float progress, String trackKey) {
        boolean kindChanged = kind != this.kind;
        float oldTarget = width.target;
        this.kind = kind;
        this.playing = playing;
        this.label = label == null ? "" : label;
        if (kind == K_EVENT) {
            android.text.TextPaint tp = new android.text.TextPaint(text);
            this.label = TextUtils.ellipsize(this.label, tp, (MAX_W - 76f) * dp, TextUtils.TruncateAt.END).toString();
            eventW = text.measureText(this.label);
        }
        this.progress = Math.max(0f, Math.min(0.9999f, progress));
        if (art != this.art) {
            this.art = art;
            artPaint.setShader(art == null ? null
                    : new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            barColor = art == null ? GREEN : dominantColor(art);
        }
        // bài mới (đổi từ bài này sang bài khác): bóng loé màu ảnh bìa + nhân vật "Cheer"
        if (kind == K_MEDIA && trackKey != null && this.trackKey != null && !trackKey.equals(this.trackKey)) {
            glowT = 0f;
            glowColor = barColor;
            jump.velocity -= 70f;          // Cheer: nhảy + vui 1.3s
            cs.happy = 1.3f;
        }
        this.trackKey = kind == K_MEDIA ? trackKey : this.trackKey;

        width.target = baseWidth(kind) * dp;
        if (kindChanged) {
            // MorphPush: cú "đẩy" nhỏ mỗi lần đổi trạng thái
            press.velocity -= width.target > oldTarget ? 160f : 100f;
        }
        reportWidth();
        kick();
    }

    int kind() {
        return kind;
    }

    /** Hiệu ứng vào lại khi bảng mở rộng thu về (MorphIn của Atoll). */
    void playEnter() {
        enterT = 0f;
        kick();
    }

    /** Chạm từ cửa sổ cảm ứng; offsetX = toạ độ x của cửa sổ cảm ứng trong view này. */
    boolean handleTouch(MotionEvent e, float offsetX) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            // mắt nhìn theo ngón tay
            float x = e.getX() + offsetX;
            float boxL = getWidth() / 2f - width.value / 2f + 15 * dp;
            touchOnCharacter = (kind == K_IDLE || kind == K_MEDIA) && !"none".equals(character.id)
                    && x >= boxL - 4 * dp && x <= boxL + 34 * dp;
            // ảnh bìa (sau nhân vật) hoặc cột sóng (mép phải) → mở app nhạc
            float artL = boxL + ("none".equals(character.id) ? 0 : 30 * dp) + 6 * dp;
            float barsR = getWidth() / 2f + width.value / 2f - 15 * dp;
            touchOnMusic = kind == K_MEDIA && !touchOnCharacter
                    && ((x >= artL - 6 * dp && x <= artL + 28 * dp) || (x >= barsR - 26 * dp && x <= barsR + 12 * dp));
            lookTX = Math.max(-1f, Math.min(1f, (x - getWidth() / 2f) / (85f * dp)));
            lookTY = 0.6f;
            nextLook = t + 2.5f;
            // Atoll: nhấn → Kick(1.4) + gợn chạm (khi bật Sóng lỏng)
            kickWave(1.4f);
            if (liquidOn) {
                clickT = 0f;
                clickX = x;
            }
        }
        boolean r = gestures.onTouchEvent(e);
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            press.target = 100f;
            kick();
        }
        return r;
    }

    private boolean touchOnCharacter, touchOnMusic;

    /** Emote của Atoll: cảm xúc ngẫu nhiên (không lặp lại cái trước), 2.4s; ngạc nhiên nhảy cao hơn. */
    private void emote() {
        int e;
        do {
            e = rng.nextInt(7);
        } while (e == lastEmotion);
        lastEmotion = e;
        cs.emotion = e;
        emotionT = 0f;
        cs.emotionT = 0f;
        jump.velocity -= e == Characters.SURPRISED ? 66f : 33f;
        performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
        kick();
    }

    private void reportWidth() {
        int w = (int) Math.ceil(Math.max(width.value, width.target));
        if (w != lastReportedW) {
            lastReportedW = w;
            listener.onPillWidth(w);
        }
    }

    // ---------------------------------------------------------------- khung hình

    /** Có thay đổi: vẽ ngay ở khung kế tiếp (huỷ lịch "ngủ" dài của chế độ Tiết kiệm nếu đang chờ). */
    private void kick() {
        Choreographer ch = Choreographer.getInstance();
        if (frameScheduled) ch.removeFrameCallback(this);
        frameScheduled = true;
        ch.postFrameCallback(this);
    }

    @Override
    public void doFrame(long now) {
        frameScheduled = false;
        // real: thời gian thật (chế độ Tiết kiệm có thể ngủ tới ~1 s giữa 2 khung); dt kẹp cho vật lý
        float real = lastNs == 0 ? 1f / 60f : Math.min((now - lastNs) / 1e9f, 1.2f);
        float dt = Math.min(real, 0.05f);
        lastNs = now;
        t += real;
        if (powerMode != 0) auraClock += real;   // Tiết kiệm: ánh sáng đứng yên
        stepLyric(dt);
        boolean moving = width.step(dt);
        moving |= heightS.step(dt);
        moving |= press.step(dt);
        moving |= jump.step(dt);
        if (!moving && lastReportedW != (int) Math.ceil(width.value)) reportWidth();
        stepCharacter(dt);
        stepMusic(dt);
        auraIn = Math.min(1f, auraIn + dt / 0.7f);
        if (glowT >= 0f) glowT = glowT + dt > 1.3f ? -1f : glowT + dt;
        if (glowT < 0f && kind == K_EVENT && eventAlarm) {   // báo động: quầng đỏ loé lặp lại
            glowT = 0f;
            glowColor = 0xFFFF453A;
        }
        if (enterT >= 0f) enterT = enterT + dt > 0.7f ? -1f : enterT + dt;
        // sóng lỏng: ripple giảm e^(−2.3·dt), pha +7.5·dt
        if (ripple > 0f) {
            ripple *= (float) Math.exp(-2.3 * dt);
            if (ripple < 0.03f) ripple = 0f;
        }
        ripplePhase += 7.5f * dt;
        if (clickT >= 0f) clickT = clickT + dt > 0.72f ? -1f : clickT + dt;
        // cảnh 4 mùa: cập nhật MỖI khung hình theo thời gian thật (15 fps của Atoll trông giật trên màn 120 Hz)
        if (seasons != null && powerMode != 0) seasons.step(dt, width.value / dp, heightS.value / dp);
        invalidate();
        if (isAttachedToWindow()) {
            frameScheduled = true;
            boolean lively = moving || playing || glowT >= 0 || enterT >= 0 || cs.emotion >= 0 || cs.greet >= 0
                    || cs.happy > 0 || cs.blink > 0 || ripple > 0 || clickT >= 0 || lyricT < 1f || kind == K_EVENT;
            // Mọi độ trễ là bội số vsync (120 Hz): 12 ms → khung kế 16.7 ms (60 fps), 28 ms → 33 ms (30 fps).
            Choreographer ch = Choreographer.getInstance();
            if (powerMode == 2) {                       // Mượt nhất
                if (lively) ch.postFrameCallback(this);  // full 120 Hz
                else ch.postFrameCallbackDelayed(this, seasons != null ? 12 : 28);
            } else if (powerMode == 1) {                // Cân bằng
                if (lively) ch.postFrameCallbackDelayed(this, 12);         // 60 fps
                else ch.postFrameCallbackDelayed(this, seasons != null ? 20 : 28);   // ~40 / 30 fps
            } else {                                    // Tiết kiệm pin
                if (lively) {
                    ch.postFrameCallbackDelayed(this, 28);                 // 30 fps
                } else {
                    // ngủ tới lần chớp mắt / đảo mắt kế tiếp (tối đa 1 s): gần như không tốn CPU/GPU
                    long ms = (long) ((Math.min(nextBlink, nextLook) - t) * 1000f);
                    ch.postFrameCallbackDelayed(this, Math.max(28, Math.min(1000, ms)));
                }
            }
        }
    }

    // ---------------------------------------------------------------- karaoke trên đảo

    private boolean lyricsPillOn = true, lyricOn;
    private final android.text.TextPaint lyricPaint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private Lyrics.Result lyricRes;
    private int lyricIdx = Integer.MIN_VALUE;
    private String lyricText = "", lyricOld = "";
    private float lyricW, lyricOldW, lyricT = 9f, lyricProg;
    private float eventW;

    /**
     * Karaoke thu gọn của Atoll (CompactLyricLine): dòng mới nảy lên 13·e^(−8.5t)·cos(13t), phóng 1−0.07·e^(−9t),
     * rõ dần trong 0.16 s; dòng cũ trượt lên 11 dp và mờ từ 0.55 trong 0.22 s; phần đã hát sáng dần.
     * Mỗi dòng mới: bề ngang co giãn theo chữ + Kick(0.7).
     */
    private void stepLyric(float dt) {
        lyricT += dt;
        MediaState m = MediaListener.current;
        Lyrics.Result res = Lyrics.current();
        // chỉ hiện khi ĐANG PHÁT: tạm dừng thì thu dòng lời lại (app nhạc chạy ngầm vẫn giữ đảo nhạc)
        boolean want = lyricsPillOn && kind == K_MEDIA && m != null && m.playing && res.status == Lyrics.SYNCED;
        if (want != lyricOn) {
            lyricOn = want;
            heightS.target = (PILL_H + (want ? LYRIC_H : 0f)) * dp;
            press.velocity -= 100f;          // MorphPush
            if (!want) lyricIdx = Integer.MIN_VALUE;
            width.target = baseWidth(kind) * dp;
            reportWidth();
        }
        if (!want) return;
        long pos = m.currentPosition() + 200;
        int i = res.lineAt(pos);
        if (res != lyricRes || i != lyricIdx) {
            lyricRes = res;
            lyricIdx = i;
            lyricOld = lyricText;
            lyricOldW = lyricW;
            String s = i >= 0 && !res.lines[i].isEmpty() ? res.lines[i] : "♪";
            lyricText = TextUtils.ellipsize(s, lyricPaint, (MAX_W - 40f) * dp, TextUtils.TruncateAt.END).toString();
            lyricW = lyricPaint.measureText(lyricText);
            lyricT = 0f;
            width.target = baseWidth(kind) * dp;
            reportWidth();
            kickWave(0.7f);
        }
        lyricProg = i >= 0 ? res.progress(i, pos) : 0f;
    }

    private void drawLyric(Canvas c, float l, float w, float y, float enterAlpha) {
        float cx = l + w / 2f;
        float base = y - (lyricPaint.descent() + lyricPaint.ascent()) / 2f;
        int fg = theme.fg();
        // dòng cũ trượt lên, mờ đi
        if (lyricT < 0.22f && !lyricOld.isEmpty()) {
            float k = lyricT / 0.22f;
            lyricPaint.setColor(fg);
            lyricPaint.setAlpha((int) (255 * 0.55f * (1f - k) * enterAlpha));
            c.drawText(lyricOld, cx - lyricOldW / 2f, base - 11 * dp * k, lyricPaint);
        }
        float rise = 13f * (float) Math.exp(-8.5f * lyricT) * (float) Math.cos(13f * lyricT) * dp;
        float sc = 1f - 0.07f * (float) Math.exp(-9f * lyricT);
        float a = Math.min(1f, lyricT / 0.16f) * enterAlpha;
        int s = c.save();
        c.scale(sc, sc, cx, y);
        float x0 = cx - lyricW / 2f, by = base + rise;
        // chưa hát: mờ; đã hát: sáng (cắt theo tiến độ dòng)
        lyricPaint.setColor(fg);
        lyricPaint.setAlpha((int) (255 * 0.42f * a));
        c.drawText(lyricText, x0, by, lyricPaint);
        c.clipRect(x0 - 2 * dp, y - 20 * dp, x0 + lyricW * lyricProg, y + 20 * dp);
        lyricPaint.setColor(theme.dark ? Color.WHITE : 0xFF000000);
        lyricPaint.setAlpha((int) (255 * a));
        c.drawText(lyricText, x0, by, lyricPaint);
        c.restoreToCount(s);
    }

    private void stepCharacter(float dt) {
        cs.t = t;
        // chớp mắt: lần đầu ở 2s, sau đó mỗi 2.2–6.2s; mở lại với tốc độ 9/s
        if (t >= nextBlink) {
            cs.blink = 1f;
            nextBlink = t + 2.2f + rng.nextFloat() * 4f;
        }
        cs.blink = Math.max(0f, cs.blink - 9f * dt);
        // không có chuột: thỉnh thoảng đảo mắt nhìn quanh
        if (t >= nextLook) {
            lookTX = (rng.nextFloat() * 2f - 1f) * 0.7f;
            lookTY = (rng.nextFloat() * 2f - 1f) * 0.45f;
            nextLook = t + 1.5f + rng.nextFloat() * 3f;
        }
        float k = Math.min(1f, 12f * dt);
        cs.lookX += (lookTX - cs.lookX) * k;
        cs.lookY += (lookTY - cs.lookY) * k;
        cs.music = kind == K_MEDIA && playing;
        float bt = cs.music ? beatTarget : 0f;
        cs.beat += (bt - cs.beat) * Math.min(1f, dt * (bt > cs.beat ? 30f : 6f));
        cs.jump = jump.value;
        if (cs.greet >= 0f) cs.greet = cs.greet + dt > 1.6f ? -1f : cs.greet + dt;
        if (cs.happy > 0f) cs.happy = Math.max(0f, cs.happy - dt);
        if (cs.emotion >= 0) {
            emotionT += dt;
            cs.emotionT = emotionT;
            if (emotionT > Characters.EMOTE_TIME) cs.emotion = -1;
        }
    }

    /** Mức âm "giả" (Android không cho đọc âm thanh app khác nếu không xin ghi âm) để bọng + nhân vật nhún. */
    private void stepMusic(float dt) {
        float peak = 0f;
        if (kind == K_MEDIA && playing) {
            double n = 0.5 + 0.25 * Math.sin(t * 9.1) + 0.15 * Math.sin(t * 15.7 + 1.3) + 0.1 * Math.sin(t * 3.3);
            peak = (float) Math.max(0, Math.min(1, n));
        }
        float a = peak > audioLevel ? 1f - (float) Math.pow(0.55, dt * 60) : 1f - (float) Math.pow(0.92, dt * 60);
        audioLevel += (peak - audioLevel) * a;
        beatTarget = Math.min(1f, peak * 1.6f) * 0.8f;
        dripPhase += dt * (2.2f + audioLevel * 5f);
        for (int i = 0; i < 4; i++) {
            float target;
            if (kind == K_MEDIA && playing) {
                // DoubleAnimation 0.25 → 1, SineEase, auto-reverse, chu kỳ ngẫu nhiên
                target = 0.625f - 0.375f * (float) Math.cos(Math.PI * (t + barPhase[i]) / barPeriod[i]);
                barScale[i] = target;
            } else {
                barScale[i] += (0.4f - barScale[i]) * Math.min(1f, dt * 10f);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        kick();
    }

    @Override
    protected void onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(this);
        frameScheduled = false;
        super.onDetachedFromWindow();
    }

    // ---------------------------------------------------------------- vẽ

    @Override
    protected void onDraw(Canvas c) {
        float w = Math.min(width.value, getWidth() - 2 * SIDE * dp);
        float h = heightS.value;                 // 34 dp, cao thêm 22 dp khi hiện karaoke
        float rowH = PILL_H * dp;
        float cx = getWidth() / 2f;
        float top = TOP * dp;
        float r = rowH / 2f;
        float l = cx - w / 2f;

        // hiệu ứng vào lại (MorphIn): trễ 90 ms, rõ dần 350 ms, phóng 0.9 → 1 trong 600 ms
        float enterAlpha = 1f, enterScale = 1f;
        if (enterT >= 0f) {
            float e = Math.max(0f, enterT - 0.09f);
            enterAlpha = cssEase.getInterpolation(Math.min(1f, e / 0.35f));
            enterScale = 0.9f + 0.1f * contentEase.getInterpolation(Math.min(1f, e / 0.6f));
        }
        float sc = press.value / 100f * enterScale;
        int save = c.save();
        c.scale(sc, sc, cx, top);   // gốc phóng: giữa mép trên

        // hình dạng: sóng lỏng (LiquidGeometry) khi bật và đang gợn / có nhạc; không thì viên thuốc + bọng nhạc
        boolean musicOn = reactiveOn && musicWavesOn;
        if (liquidOn && (ripple > 0f || (musicOn && kind == K_MEDIA && playing))) {
            buildLiquid(shape, l, top, w / dp, h / dp, PILL_H / 2f);
        } else {
            float bump = musicOn && audioLevel > 0.02f ? audioLevel * 5.5f * dp : 0f;
            float bumpX = cx + (float) Math.sin(dripPhase * 0.6f) * w * 0.22f;
            buildShape(shape, l, top, w, h, r, bump, bumpX);
        }

        // ---- bóng: chỉ vẽ BÊN NGOÀI viên thuốc (thân kính nửa trong suốt không bị lộ đen)
        //      tối thường 0.38/34/6; kính & sáng 0.18/24/8; bài mới loé màu ảnh bìa
        boolean soft = theme.softShadow();
        float baseA = soft ? 0.18f : 0.38f, baseBlur = soft ? 12f : 17f, baseDy = soft ? 8f : 6f;
        float g = glowT >= 0f ? 1f - (float) Math.pow(1f - glowT / 1.3f, 3) : 1f;
        int shCol = glowT >= 0f ? lerpColor(glowColor, Color.BLACK, g) : Color.BLACK;
        float shA = glowT >= 0f ? 1f + (baseA - 1f) * g : baseA;
        shadowBlur = baseBlur * dp;
        float shDy = (glowT >= 0f ? baseDy * g : baseDy) * dp;
        if (showShadow || glowT >= 0f) {
            int s2 = c.save();
            c.clipOutPath(shape);
            // Bóng mờ dựng SẴN thành ảnh (9-patch kéo giãn ngang) thay cho setShadowLayer: setShadowLayer
            // trên Path đổi mỗi khung hình bắt GPU làm mờ lại + giữ mặt nạ mới -> bộ nhớ GL phình hàng trăm MB.
            // Loé màu: trộn ảnh mờ thường và ảnh mờ 26 dp theo tiến độ (không dựng lại mỗi khung).
            int alpha = (int) (255 * shA * enterAlpha);
            if (glowT >= 0f) {
                drawShadow(c, true, l, top, w, h, r, shDy, withAlpha(shCol, (int) (alpha * (1f - g))));
                drawShadow(c, false, l, top, w, h, r, shDy, withAlpha(shCol, (int) (alpha * g)));
            } else {
                drawShadow(c, false, l, top, w, h, r, shDy, withAlpha(shCol, alpha));
            }
            c.restoreToCount(s2);
        }

        // ---- thân (màu theme, kính thì nửa trong suốt)
        int fill = theme.fill();
        body.setColor(fill);
        body.setAlpha((int) (Color.alpha(fill) * enterAlpha));
        c.drawPath(shape, body);
        ensureShaders(l, top, w, h);

        c.save();
        c.clipPath(shape);
        // ---- cảnh 4 mùa (trên thân, dưới nội dung)
        if (seasons != null) {
            int s3 = c.save();
            c.translate(l, top);
            c.scale(dp, dp);
            seasons.draw(c);
            c.restoreToCount(s3);
        }
        // ---- Liquid glass: viền sáng trong + vệt sáng mép trên + lớp bóng (SeasonView "liquid")
        if (theme.glass == Themes.GLASS_LIQUID) drawLiquidGlass(c, top, enterAlpha);
        // ---- aura
        if (!auraOff) drawAura(c, l, top, w, h, enterAlpha);
        // ---- nội dung
        drawContent(c, l, top, w, rowH, r, enterAlpha);
        // ---- dòng karaoke (hiện dần theo chiều cao)
        float extra = h - rowH;
        if (extra > 2 * dp && !lyricText.isEmpty()) {
            drawLyric(c, l, w, top + rowH + extra / 2f - 3 * dp, enterAlpha * Math.min(1f, extra / (LYRIC_H * dp)));
        }
        // ---- gợn chạm (chỉ khi bật Sóng lỏng)
        if (clickT >= 0f) drawClickRipple(c, w, h, top);
        c.restore();

        // ---- viền 1 px (tối: gradient trắng #24→#06; sáng: #16000000)
        rim.setAlpha((int) (255 * enterAlpha));
        c.drawPath(shape, rim);
        c.restoreToCount(save);
    }

    // ---------------------------------------------------------------- bóng dựng sẵn (9-patch)

    private float shadowBlur;
    private final Bitmap[] shBmp = new Bitmap[2];        // [0] bóng thường, [1] bóng loé 26 dp
    private final float[] shKey = {-1, -1};               // blur*1000 + h: dựng lại khi đổi theme/chiều cao
    private final int[] shPad = new int[2], shCap = new int[2];
    private final Paint shPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Rect shSrc = new android.graphics.Rect();
    private final RectF shDst = new RectF();
    private final int[] shSx = new int[4];
    private final float[] shDx = new float[4], shDy = new float[4];

    private void drawShadow(Canvas c, boolean glow, float l, float top, float w, float h, float r, float dy, int color) {
        if (Color.alpha(color) == 0) return;
        int i = glow ? 1 : 0;
        float blur = glow ? 26f * dp : shadowBlur;
        r = Math.round(Math.min(r, h / 2f));
        float key = blur * 1000f + r;
        if (shBmp[i] == null || shKey[i] != key) {
            // ảnh vuông nhỏ: 4 góc mờ + 2 px giữa để kéo giãn (9-patch) → đổi rộng / cao không phải dựng lại
            int pad = (int) Math.ceil(blur * 1.2f);
            int cap = (int) Math.ceil(r) + pad;
            int bw = cap * 2 + 2;
            if (shBmp[i] != null) shBmp[i].recycle();
            Bitmap b = Bitmap.createBitmap(bw, bw, Bitmap.Config.ALPHA_8);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setMaskFilter(new android.graphics.BlurMaskFilter(blur * 0.75f, android.graphics.BlurMaskFilter.Blur.NORMAL));
            new Canvas(b).drawRoundRect(pad, pad, bw - pad, bw - pad, r, r, p);
            shBmp[i] = b;
            shKey[i] = key;
            shPad[i] = pad;
            shCap[i] = cap;
        }
        Bitmap b = shBmp[i];
        int pad = shPad[i], cap = shCap[i], bw = b.getWidth();
        float x0 = l - pad, y0 = top - pad + dy, x1 = l + w + pad, y1 = top + h + pad + dy;
        shPaint.setColor(color);
        int[] sx = shSx;
        float[] dx = shDx, dyy = shDy;
        sx[0] = 0; sx[1] = cap; sx[2] = cap + 2; sx[3] = bw;
        dx[0] = x0; dx[1] = x0 + cap; dx[2] = x1 - cap; dx[3] = x1;
        dyy[0] = y0; dyy[1] = y0 + cap; dyy[2] = y1 - cap; dyy[3] = y1;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                if (dx[col + 1] <= dx[col] || dyy[row + 1] <= dyy[row]) continue;
                shSrc.set(sx[col], sx[row], sx[col + 1], sx[row + 1]);
                shDst.set(dx[col], dyy[row], dx[col + 1], dyy[row + 1]);
                c.drawBitmap(b, shSrc, shDst, shPaint);
            }
        }
    }

    // ---------------------------------------------------------------- theme / kính / sóng lỏng

    private Themes.Theme theme = Themes.DEFAULT;
    private boolean themeApplied;
    private Seasons seasons;
    private boolean liquidOn, musicWavesOn = true, reactiveOn = true;
    private float waveK = 1f;
    private float ripple, ripplePhase;
    private float clickT = -1f, clickX;
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private android.graphics.RadialGradient clickShader;

    /** Kick của Atoll: gợn sóng viền (chỉ có tác dụng khi bật Sóng lỏng). */
    void kickWave(float px) {
        if (!liquidOn) return;
        ripple = Math.min(7f * waveK, ripple + px * waveK);
        kick();
    }

    private void drawLiquidGlass(Canvas c, float top, float enterAlpha) {
        boolean dark = theme.dark;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2f * dp);
        ringPaint.setColor(dark ? 0x2EFFFFFF : 0x59FFFFFF);
        ringPaint.setAlpha((int) ((dark ? 0x2E : 0x59) * enterAlpha));
        c.drawPath(shape, ringPaint);
        topLine.setStyle(Paint.Style.STROKE);
        topLine.setStrokeWidth(3f * dp);
        topLine.setAlpha((int) (255 * enterAlpha));
        c.drawPath(shape, topLine);
        sheen.setAlpha((int) (255 * enterAlpha));
        c.drawPath(shape, sheen);
    }

    /** Gợn chạm: hình tròn bán kính max(W,H)·0.85 phóng 0.04→1 trong 700 ms, mờ dần từ 160 ms trong 560 ms. */
    private void drawClickRipple(Canvas c, float w, float h, float top) {
        float k = 1f - (float) Math.pow(1f - Math.min(1f, clickT / 0.7f), 3);
        float a = clickT < 0.16f ? 1f : Math.max(0f, 1f - (clickT - 0.16f) / 0.56f);
        if (clickShader == null) {
            int base = theme.dark ? 0xFFFFFF : 0x000000;
            clickShader = new android.graphics.RadialGradient(0, 0, 1,
                    new int[]{base, 0x16000000 | base, 0x30000000 | base, base},
                    new float[]{0f, 0.72f, 0.93f, 1f}, Shader.TileMode.CLAMP);
        }
        float rad = Math.max(w, h) * 0.85f * (0.04f + 0.96f * k);
        int s = c.save();
        c.translate(clickX, top + h / 2f);
        c.scale(rad, rad);
        clickPaint.setShader(clickShader);
        clickPaint.setAlpha((int) (255 * a));
        c.drawCircle(0, 0, 1, clickPaint);
        c.restoreToCount(s);
    }

    /**
     * LiquidGeometry của Atoll: lấy mẫu quanh chu vi (cạnh thẳng mỗi 5 dp, cung n = max(4, R·π/2/4)),
     * đẩy mỗi điểm theo pháp tuyến: gợn = ripple·(0.3+0.7·y/H)·sin(2π·waves·s/L − phase);
     * mép dưới thêm "giọt" theo nhạc. Toạ độ tính theo dp rồi đổi sang px.
     */
    private void buildLiquid(Path p, float l, float top, float W, float H, float R) {
        R = Math.min(R, H / 2f);
        float L = 2 * (W - 2 * R) + 2 * (H - 2 * R) + (float) (2 * Math.PI * R);
        int waves = Math.max(3, Math.round(L / 150f));
        boolean playingNow = kind == K_MEDIA && playing && reactiveOn && musicWavesOn;
        float drip = (playingNow ? 1.2f + 9f * audioLevel : (musicWavesOn ? 9f * audioLevel : 0f)) * waveK;
        p.reset();
        liqS = 0f;
        liqFirst = true;
        // trên: trái → phải
        for (float x = R; x <= W - R; x += 5) liq(p, l, top, x, 0, 0, -1, W, H, R, L, waves, drip, false);
        arcPts(p, l, top, W - R, R, R, -90, 0, W, H, L, waves, drip);
        for (float y = R; y <= H - R; y += 5) liq(p, l, top, W, y, 1, 0, W, H, R, L, waves, drip, false);
        arcPts(p, l, top, W - R, H - R, R, 0, 90, W, H, L, waves, drip);
        for (float x = W - R; x >= R; x -= 5) liq(p, l, top, x, H, 0, 1, W, H, R, L, waves, drip, true);
        arcPts(p, l, top, R, H - R, R, 90, 180, W, H, L, waves, drip);
        for (float y = H - R; y >= R; y -= 5) liq(p, l, top, 0, y, -1, 0, W, H, R, L, waves, drip, false);
        arcPts(p, l, top, R, R, R, 180, 270, W, H, L, waves, drip);
        p.close();
    }

    private float liqS, liqPX, liqPY;
    private boolean liqFirst;

    private void arcPts(Path p, float l, float top, float cxx, float cyy, float R, float a0, float a1,
                        float W, float H, float L, int waves, float drip) {
        int n = Math.max(4, (int) (R * Math.PI / 2 / 4));
        for (int i = 1; i <= n; i++) {
            double a = Math.toRadians(a0 + (a1 - a0) * i / n);
            float nx = (float) Math.cos(a), ny = (float) Math.sin(a);
            liq(p, l, top, cxx + nx * R, cyy + ny * R, nx, ny, W, H, R, L, waves, drip, false);
        }
    }

    private void liq(Path p, float l, float top, float x, float y, float nx, float ny,
                     float W, float H, float R, float L, int waves, float drip, boolean bottom) {
        if (!liqFirst) liqS += (float) Math.hypot(x - liqPX, y - liqPY);
        liqPX = x;
        liqPY = y;
        float d = ripple * (0.3f + 0.7f * y / H) * (float) Math.sin(2 * Math.PI * waves * liqS / L - ripplePhase);
        if (bottom && drip > 0f) {
            float bt = (W - R - x) / Math.max(1f, W - 2 * R);
            d += Math.max(0f, drip * (float) Math.sin(Math.PI * bt)
                    * (0.55f + 0.45f * (float) Math.sin(9 * bt + dripPhase) * (float) Math.cos(4 * bt - 0.7f * dripPhase)));
        }
        float px = l + (x + nx * d) * dp, py = top + (y + ny * d) * dp;
        if (liqFirst) {
            p.moveTo(px, py);
            liqFirst = false;
        } else {
            p.lineTo(px, py);
        }
    }

    /** Viên thuốc; mép dưới có một bọng phồng khi có nhạc (PillGeometry của Atoll). */
    private void buildShape(Path p, float l, float top, float w, float h, float r, float bump, float bumpX) {
        float b = top + h;
        p.reset();
        p.moveTo(l + r, top);
        p.lineTo(l + w - r, top);
        tmp.set(l + w - 2 * r, top, l + w, top + 2 * r);
        p.arcTo(tmp, -90, 90, false);
        tmp.set(l + w - 2 * r, b - 2 * r, l + w, b);
        p.arcTo(tmp, 0, 90, false);
        float half = Math.min(40 * dp, Math.max(6 * dp, (w - 2 * r) / 2f));
        if (bump > 0.2f * dp && w - 2 * r > 14 * dp) {
            float bx = Math.max(l + r + half, Math.min(l + w - r - half, bumpX));
            p.lineTo(bx + half, b);
            p.cubicTo(bx + 0.5f * half, b, bx + 0.45f * half, b + bump, bx, b + bump);
            p.cubicTo(bx - 0.45f * half, b + bump, bx - 0.5f * half, b, bx - half, b);
        }
        p.lineTo(l + r, b);
        tmp.set(l, b - 2 * r, l + 2 * r, b);
        p.arcTo(tmp, 90, 90, false);
        tmp.set(l, top, l + 2 * r, top + 2 * r);
        p.arcTo(tmp, 180, 90, false);
        p.close();
    }

    /**
     * Shader của aura / viền chỉ dựng lại khi bề ngang hoặc vị trí đổi (sau khi lò xo dừng thì không đổi nữa),
     * không tạo object mới mỗi khung hình. Hiệu ứng trượt dùng ma trận dịch trên chính ComposeShader:
     * mặt nạ là gradient dọc nên dịch ngang không ảnh hưởng.
     */
    private void ensureShaders(float l, float top, float w, float h) {
        if (Math.abs(w - shaderW) < 0.5f && Math.abs(l - shaderL) < 0.5f && Math.abs(h - shaderH) < 0.5f
                && auraShader != null) return;
        shaderW = w;
        shaderL = l;
        shaderH = h;
        float band = Math.max(1f, w / 2f);
        int[] cols = {auraColors[0], auraColors[1], auraColors[2], auraColors[0]};
        LinearGradient colors = new LinearGradient(l, 0, l + band, 0, cols, null, Shader.TileMode.REPEAT);
        LinearGradient mask = new LinearGradient(0, top, 0, top + h,
                new int[]{0x00000000, 0x00000000, 0x70000000, 0xB0000000},
                new float[]{0f, 0.5f, 0.85f, 1f}, Shader.TileMode.CLAMP);
        auraShader = new ComposeShader(colors, mask, PorterDuff.Mode.DST_IN);
        LinearGradient colors2 = new LinearGradient(l, 0, l + band, 0, cols, null, Shader.TileMode.REPEAT);
        LinearGradient lineMask = new LinearGradient(0, top, 0, top + h,
                new int[]{0x00000000, 0x00000000, 0xFF000000}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        auraLineShader = new ComposeShader(colors2, lineMask, PorterDuff.Mode.DST_IN);
        rimShader = new LinearGradient(0, top, 0, top + h * 0.7f, theme.rimTop(), theme.rimBottom(), Shader.TileMode.CLAMP);
        int lineA = theme.dark ? 0x4D : 0x8C;
        topLine.setShader(new LinearGradient(0, top, 0, top + Math.min(h * 0.6f, 30 * dp),
                (lineA << 24) | 0xFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        sheen.setShader(new LinearGradient(0, top, 0, top + h, 0x12FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        clickShader = null;
        aura.setShader(auraShader);
        auraLine.setShader(auraLineShader);
        rim.setShader(rimShader);
    }

    private void drawAura(Canvas c, float l, float top, float w, float h, float enterAlpha) {
        float band = Math.max(1f, w / 2f);
        auraM.setTranslate((auraClock % 4f) / 4f * band, 0);   // trượt sang phải 1 chu kỳ mỗi 4s
        auraShader.setLocalMatrix(auraM);
        auraLineShader.setLocalMatrix(auraM);
        // thở: 0.45 ↔ 0.9, 3s mỗi chiều, sine in-out
        float breath = 0.675f - 0.225f * (float) Math.cos(Math.PI * auraClock / 3.0);
        aura.setAlpha((int) (255 * breath * auraIn * enterAlpha));
        c.drawRect(l, top, l + w, top + h + 6 * dp, aura);
        auraLine.setAlpha((int) (255 * 0.55f * auraIn * enterAlpha));
        c.drawPath(shape, auraLine);
    }

    private void drawContent(Canvas c, float l, float top, float w, float h, float r, float enterAlpha) {
        int alpha = (int) (255 * enterAlpha);
        float cy = top + h / 2f;
        float x = l + 15 * dp;                       // trái: cách mép 15 (Margin 15,0 của CompactView)
        fill.setAlpha(alpha);
        stroke.setAlpha(alpha);

        if (kind == K_TIMER || kind == K_CHARGE || kind == K_EVENT) {
            // LiveSlot 22×22 thay cho nhân vật + ảnh bìa
            if (kind == K_TIMER) drawRing(c, x + 11 * dp, cy, alpha);
            else if (kind == K_EVENT && eventIcon != null && !eventIcon.isRecycled()) {
                iconDst.set(x, cy - 11 * dp, x + 22 * dp, cy + 11 * dp);
                iconPaint.setAlpha(alpha);
                c.drawBitmap(eventIcon, null, iconDst, iconPaint);
            }
            else if (kind == K_EVENT && eventEmoji != null) drawEmoji(c, x + 11 * dp, cy, alpha);
            else if (kind == K_EVENT) drawBell(c, x + 11 * dp, cy, alpha);
            else drawBolt(c, x + 11 * dp, cy, alpha);
        } else {
            Characters.setInk(theme.fg(), theme.playFg());
            Characters.draw(c, character, x, cy - 11 * dp, dp, cs, alpha);
            Characters.setInk(Color.WHITE, Color.BLACK);
            x += ("none".equals(character.id) ? 0 : 30) * dp;
            if (kind == K_MEDIA) drawArt(c, x + 6 * dp, cy, alpha);
        }

        // phải: cách mép 15; chữ 13 SemiBold (dời từ giữa sang phải vì lỗ camera)
        float right = l + w - 15 * dp;
        if (kind == K_MEDIA) right = drawBars(c, right, cy, alpha) - 10 * dp;
        if (kind == K_IDLE || kind == K_MEDIA) {           // bỏ đồng hồ (thanh trạng thái đã có giờ)
            // đèn báo riêng tư (Atoll PrivacyMonitor): chấm xanh = camera, chấm cam = micro đang được dùng
            float px = right - 3.5f * dp;
            if (camOn) {
                fill.setColor(0xFF30D158);
                fill.setAlpha(alpha);
                c.drawCircle(px, cy, 3.5f * dp, fill);
                px -= 11 * dp;
            }
            if (micOn) {
                fill.setColor(0xFFFF9F0A);
                fill.setAlpha(alpha);
                c.drawCircle(px, cy, 3.5f * dp, fill);
                px -= 11 * dp;
            }
            // thông tin nhỏ lúc rảnh: tốc độ mạng / báo thức sắp reo (chỉ khi đảo rảnh, không đè nhạc)
            if (kind == K_IDLE && !idleInfo.isEmpty()) {
                small.setColor(theme.fg2());
                small.setAlpha(alpha);
                small.setTextAlign(Paint.Align.RIGHT);
                c.drawText(idleInfo, (camOn || micOn) ? px + 3.5f * dp : right, cy - (small.descent() + small.ascent()) / 2f, small);
            }
            return;
        }
        String txt = label;
        text.setColor(kind == K_CHARGE ? GREEN : kind == K_EVENT && eventAlarm ? 0xFFFF453A : theme.fg());
        text.setAlpha(alpha);
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(txt, right, cy - (text.descent() + text.ascent()) / 2f, text);
    }

    private void drawArt(Canvas c, float x, float cy, int alpha) {
        float s = 22 * dp, rad = 7 * dp;
        tmp.set(x, cy - s / 2f, x + s, cy + s / 2f);
        if (art != null) {
            float k = Math.max(s / art.getWidth(), s / art.getHeight());
            m.reset();
            m.setScale(k, k);
            m.postTranslate(tmp.centerX() - art.getWidth() * k / 2f, tmp.centerY() - art.getHeight() * k / 2f);
            artPaint.getShader().setLocalMatrix(m);
            artPaint.setAlpha(alpha);
            c.drawRoundRect(tmp, rad, rad, artPaint);
        } else {
            fill.setColor(0x26FFFFFF);
            fill.setAlpha(alpha * 0x26 / 255);
            c.drawRoundRect(tmp, rad, rad, fill);
        }
    }

    /** 4 vạch 3×16, bo 1.5, bước 5 — trả về mép trái của cụm vạch. */
    private float drawBars(Canvas c, float right, float cy, int alpha) {
        float bw = 3 * dp, pitch = 5 * dp, maxH = 16 * dp;
        float left = right - 4 * pitch + 2 * dp;
        fill.setColor(barColor);
        fill.setAlpha(alpha);
        for (int i = 0; i < 4; i++) {
            float bx = left + i * pitch;
            float bh = maxH * barScale[i];
            c.drawRoundRect(bx, cy - bh / 2f, bx + bw, cy + bh / 2f, 1.5f * dp, 1.5f * dp, fill);
        }
        return left;
    }

    private void drawRing(Canvas c, float x, float y, int alpha) {
        float rr = 9.75f * dp;
        stroke.setStrokeWidth(2.5f * dp);
        stroke.setColor(0x38FFFFFF);
        stroke.setAlpha(alpha * 0x38 / 255);
        c.drawCircle(x, y, rr, stroke);
        if (progress > 0f) {
            stroke.setColor(GREEN);
            stroke.setAlpha(alpha);
            tmp.set(x - rr, y - rr, x + rr, y + rr);
            c.drawArc(tmp, -90, 360 * progress, false, stroke);
        }
        // biểu tượng hẹn giờ 11 dp ở giữa
        stroke.setStrokeWidth(1.2f * dp);
        stroke.setColor(Color.WHITE);
        stroke.setAlpha(alpha);
        c.drawCircle(x, y + 0.6f * dp, 4.3f * dp, stroke);
        c.drawLine(x, y + 0.6f * dp, x, y - 2f * dp, stroke);
        c.drawLine(x - 1.5f * dp, y - 4.9f * dp, x + 1.5f * dp, y - 4.9f * dp, stroke);
    }

    private boolean camOn, micOn;
    private String idleInfo = "";
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Chữ nhỏ bên phải lúc đảo rảnh (vd "⏰ 06:30", "↓ 2.4 MB/s"); "" = không hiện. */
    void setIdleInfo(String s) {
        if (s == null) s = "";
        if (s.equals(idleInfo)) return;
        idleInfo = s;
        if (small.getTextSize() < 2) {
            small.setTextSize(11.5f * getResources().getDisplayMetrics().scaledDensity);
            small.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            small.setFontFeatureSettings("tnum");
        }
        kick();
    }

    /** Đèn báo camera / micro đang được app khác dùng. */
    void setPrivacy(boolean cam, boolean mic) {
        if (cam == camOn && mic == micOn) return;
        camOn = cam;
        micOn = mic;
        kick();
    }

    // ---- sự kiện nhà thông minh: biểu tượng theo loại, báo động = chữ đỏ + quầng đỏ nhấp nháy

    private String eventEmoji;
    private boolean eventAlarm;
    private final Paint emojiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Bitmap eventIcon;
    private final RectF iconDst = new RectF();
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    /** Gọi TRƯỚC setState(K_EVENT…). icon (vd mũi tên rẽ của Maps) > emoji > chuông (nhắc nhở). */
    void setEventStyle(String emoji, Bitmap icon, boolean alarm) {
        eventEmoji = emoji;
        eventIcon = icon;
        eventAlarm = alarm;
        if (alarm) {
            glowT = 0f;
            glowColor = 0xFFFF453A;
        }
        kick();
    }

    private void drawEmoji(Canvas c, float x, float y, int alpha) {
        emojiPaint.setTextSize(16 * dp);
        emojiPaint.setTextAlign(Paint.Align.CENTER);
        emojiPaint.setAlpha(alpha);
        float sc = eventAlarm ? 1f + 0.12f * (float) Math.abs(Math.sin(t * 6)) : 1f;   // báo động: nhịp đập
        int s = c.save();
        c.scale(sc, sc, x, y);
        c.drawText(eventEmoji, x, y - (emojiPaint.descent() + emojiPaint.ascent()) / 2f, emojiPaint);
        c.restoreToCount(s);
    }

    /** Chuông nhắc nhở lắc nhẹ trong 22 dp. */
    private void drawBell(Canvas c, float x, float y, int alpha) {
        int s = c.save();
        c.rotate(14f * (float) Math.sin(t * 9) * (float) Math.max(0, Math.sin(t * 1.6)), x, y - 8 * dp);
        bolt.reset();
        float u = dp;
        bolt.moveTo(x - 6.5f * u, y + 4 * u);
        bolt.cubicTo(x - 5 * u, y + 2 * u, x - 6 * u, y - 7 * u, x, y - 7.5f * u);
        bolt.cubicTo(x + 6 * u, y - 7 * u, x + 5 * u, y + 2 * u, x + 6.5f * u, y + 4 * u);
        bolt.close();
        fill.setColor(theme.accent);
        fill.setAlpha(alpha);
        c.drawPath(bolt, fill);
        c.drawCircle(x, y + 6.3f * u, 1.8f * u, fill);
        c.restoreToCount(s);
    }

    private final Path bolt = new Path();

    private void drawBolt(Canvas c, float x, float y, int alpha) {
        float u = dp;
        bolt.reset();
        bolt.moveTo(x + 1.5f * u, y - 9 * u);
        bolt.lineTo(x - 5 * u, y + 1.5f * u);
        bolt.lineTo(x - 0.5f * u, y + 1.5f * u);
        bolt.lineTo(x - 1.5f * u, y + 9 * u);
        bolt.lineTo(x + 5 * u, y - 1.5f * u);
        bolt.lineTo(x + 0.5f * u, y - 1.5f * u);
        bolt.close();
        fill.setColor(GREEN);
        fill.setAlpha((int) (alpha * (0.75f + 0.25f * (float) Math.sin(t * 4))));
        c.drawPath(bolt, fill);
    }

    // ---------------------------------------------------------------- màu

    /** DominantColor của Atoll: thu ảnh còn cạnh dài 12 px, trọng số theo độ rực, đẩy kênh cao nhất lên 235. */
    static int dominantColor(Bitmap b) {
        try {
            int w = b.getWidth(), h = b.getHeight();
            float k = 12f / Math.max(w, h);
            Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)), true);
            double rr = 0, gg = 0, bb = 0, ws = 0;
            for (int y = 0; y < s.getHeight(); y++) {
                for (int x = 0; x < s.getWidth(); x++) {
                    int p = s.getPixel(x, y);
                    int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
                    int mx = Math.max(R, Math.max(G, B)), mn = Math.min(R, Math.min(G, B));
                    double wt = 0.05 + (mx - mn) / 255.0 * mx / 255.0;
                    rr += R * wt;
                    gg += G * wt;
                    bb += B * wt;
                    ws += wt;
                }
            }
            if (s != b) s.recycle();
            rr /= ws;
            gg /= ws;
            bb /= ws;
            double top = Math.max(rr, Math.max(gg, bb));
            double boost = top > 0 ? 235 / top : 1;
            return Color.rgb((int) Math.min(255, rr * boost), (int) Math.min(255, gg * boost), (int) Math.min(255, bb * boost));
        } catch (RuntimeException ex) {
            return GREEN;
        }
    }

    private static int lerpColor(int a, int b, float f) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return Color.rgb((int) (ar + (br - ar) * f), (int) (ag + (bg - ag) * f), (int) (ab + (bb - ab) * f));
    }

    private static int withAlpha(int c, int a) {
        return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF);
    }
}
