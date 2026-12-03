package vn.islanddrop;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Màn hình cài đặt kiểu kính, 2 mục:
 *  - Dynamic: tuỳ biến đảo (chủ đề, 4 mùa, ánh sáng, nhân vật, hoạt ảnh, sóng lỏng, kích thước);
 *  - Trợ năng: quyền và tính năng hệ thống (khay kéo thả, Trợ năng, ngân hàng, ô cài đặt nhanh).
 * Xem trước viên đảo trực tiếp ở trên; đổi mục bằng hiệu ứng Reveal của Atoll.
 */
public class MainActivity extends Activity {

    static final String PREFS = "settings";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_ALWAYS = "always_island";

    // ---------------------------------------------------------------- tiện ích dùng chung (file khác gọi)

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabledPref(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    static boolean isAlwaysIsland(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ALWAYS, false);
    }

    static void setAlwaysIsland(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ALWAYS, on).apply();
    }

    static String character(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getString("character", "eyes");
    }

    // ---------------------------------------------------------------- màn hình

    private PillView preview;
    private LinearLayout content;
    private View indicator;
    private TextView[] seg;
    private int section = -1;
    private float dp;
    private final PathInterpolator easeOut = new PathInterpolator(0.16f, 1f, 0.3f, 1f);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dp = GlassUi.dp(this);
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(0xFF0A0F1D);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GlassUi.Backdrop());
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(16), px(54), px(16), px(40));
        scroll.addView(col);
        root.addView(scroll);
        setContentView(root);

        col.addView(GlassUi.text(this, "IslandDrop", 30, Color.WHITE, true));
        TextView sub = GlassUi.text(this, "Dynamic Island cho Android · phong cách Atoll", 13.5f, GlassUi.FG2, false);
        sub.setPadding(0, px(2), 0, px(14));
        col.addView(sub);
        col.addView(previewCard());
        col.addView(sectionSwitch());

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        col.addView(content);
        showSection(0, false);

        // Bật nhanh từ máy tính: adb shell am start -n vn.islanddrop/.MainActivity --ez start true
        if (getIntent().getBooleanExtra("start", false) && Settings.canDrawOverlays(this)) {
            setEnabledPref(this, true);
            startForegroundService(new Intent(this, DropService.class));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // quyền có thể vừa đổi (vd vừa cấp trong Cài đặt): chỉ dựng lại khi thật sự đổi, để không xoá chữ
        // đang gõ dở trong ô tài khoản / mã GitHub khi người dùng chuyển app đi chép mã rồi quay lại
        if (section == 1 && !permSignature().equals(shownPerms)) showSection(1, false);
    }

    private String shownPerms = "";

    private String permSignature() {
        String en = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String nl = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return Settings.canDrawOverlays(this) + "|" + (en != null && en.contains(getPackageName() + "/")) + ViewerWatcher.connected
                + "|" + (nl != null && nl.contains(getPackageName() + "/"))
                + "|" + checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                + "|" + checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                + "|" + getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())
                + "|" + DropService.running;
    }

    /**
     * Back ở màn hình gốc (Android 12+) chỉ đưa app xuống nền, Activity vẫn sống cùng tiến trình
     * với viên đảo -> gỡ hết ô chủ đề / nhân vật / xem trước để GPU giải phóng bộ đệm, lúc mở lại dựng lại.
     */
    @Override
    protected void onStop() {
        super.onStop();
        content.removeAllViews();
        tiles.clear();
        if (preview != null && previewHost != null) previewHost.removeView(preview);   // dừng vòng khung hình
        hidden = true;
    }

    private boolean hidden;
    private FrameLayout previewHost;
    private FrameLayout.LayoutParams previewLp;

    @Override
    protected void onRestart() {
        super.onRestart();
        if (!hidden) return;
        hidden = false;
        if (preview != null && preview.getParent() == null) previewHost.addView(preview, previewLp);
        if (section != 1) showSection(section, false);   // mục 1 đã dựng lại ở onResume
    }

    @Override
    public void onBackPressed() {
        finish();   // đóng hẳn, không giữ giao diện cài đặt trong RAM
    }

    private int px(float v) {
        return (int) (v * dp + 0.5f);
    }

    // ---------------------------------------------------------------- thanh chuyển mục (vệt chọn trượt lò xo)

    private View sectionSwitch() {
        FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(22));
        bg.setColor(0x33000000);
        bg.setStroke(px(1), 0x1FFFFFFF);
        box.setBackground(bg);
        box.setPadding(px(4), px(4), px(4), px(4));

        indicator = new View(this);
        GradientDrawable ind = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x4DFFFFFF, 0x2EFFFFFF});
        ind.setCornerRadius(px(18));
        ind.setStroke(px(1), 0x33FFFFFF);
        indicator.setBackground(ind);
        box.addView(indicator, new FrameLayout.LayoutParams(0, px(40)));

        LinearLayout row = new LinearLayout(this);
        String[] names = {"✦  Dynamic", "♿  Trợ năng"};
        seg = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = GlassUi.text(this, names[i], 15, GlassUi.FG2, true);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                showSection(idx, true);
            });
            seg[i] = t;
            row.addView(t, new LinearLayout.LayoutParams(0, px(40), 1f));
        }
        box.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(40)));
        box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int half = (r - l - px(8)) / 2;
            ViewGroup.LayoutParams lp = indicator.getLayoutParams();
            if (lp.width != half) {
                lp.width = half;
                indicator.setLayoutParams(lp);
                indicator.setTranslationX(section * half);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px(14);
        box.setLayoutParams(lp);
        return box;
    }

    private void showSection(int s, boolean animate) {
        int old = section;
        section = s;
        for (int i = 0; i < seg.length; i++) seg[i].setTextColor(i == s ? Color.WHITE : GlassUi.FG2);
        int half = indicator.getWidth();
        if (half > 0) {
            if (animate) indicator.animate().translationX(s * half).setDuration(420)
                    .setInterpolator(new OvershootInterpolator(1.1f)).start();
            else indicator.setTranslationX(s * half);
        }
        content.removeAllViews();
        if (s == 0) buildDynamic();
        else buildAccessibility();
        // Reveal của Atoll: khung trượt ±26 dp (chỉ dịch, không vẽ lại); từng thẻ tự rõ dần so le qua lớp GPU.
        // (Trước đây làm mờ + phóng cả khung dài nhiều màn hình → giật.)
        float dir = old < 0 ? 0 : (s > old ? 1 : s < old ? -1 : 0);
        content.setTranslationX(26 * dp * dir);
        content.animate().translationX(0).setDuration(animate ? 500 : 260).setInterpolator(easeOut).start();
    }

    private void changed() {
        IslandSettings.changed(this);
        if (preview != null) {
            preview.applySettings();
            preview.setCharacter(character(this));
        }
    }

    /** Thẻ xuất hiện so le (stagger) cho mượt. */
    private void addCard(View card) {
        int i = content.getChildCount();
        card.setAlpha(0f);
        card.setTranslationY(14 * dp);
        content.addView(card);
        card.animate().alpha(1f).translationY(0).setStartDelay(40L * i).setDuration(420)
                .setInterpolator(easeOut).withLayer().start();
    }

    // ---------------------------------------------------------------- xem trước

    private View previewCard() {
        LinearLayout card = GlassUi.card(this);
        FrameLayout screen = new FrameLayout(this);
        GradientDrawable sbg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF1B2540, 0xFF2B1D45, 0xFF162033});
        sbg.setCornerRadius(px(22));
        screen.setBackground(sbg);
        preview = new PillView(this, new PillView.Listener() {
            @Override public void onTap() { preview.playEnter(); }
            @Override public void onSwipeDown() { }
            @Override public void onSwipeHorizontal(int dir) { }
            @Override public void onPillWidth(int px) { }
        });
        preview.setCharacter(character(this));
        preview.setOnTouchListener((v, e) -> preview.handleTouch(e, 0));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(PillView.windowWidthPx(this), PillView.windowHeightPx(this));
        plp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        plp.topMargin = px(10);
        screen.addView(preview, plp);
        previewHost = screen;
        previewLp = plp;
        card.addView(screen, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(64)));
        TextView hint = GlassUi.text(this, "Chạm nhân vật để xem cảm xúc · thay đổi áp dụng ngay", 12, GlassUi.FG3, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, px(10), 0, px(4));
        card.addView(hint);
        card.addView(GlassUi.row(this, "Đảo luôn hiện", "Viên đảo kiểu Atoll quanh camera",
                new GlassUi.Toggle(this, isAlwaysIsland(this), on -> {
                    setAlwaysIsland(this, on);
                    if (on) ensureService();
                    if (DropService.instance != null) DropService.instance.applyAlwaysIsland();
                })));
        return card;
    }

    private void ensureService() {
        if (!Settings.canDrawOverlays(this)) {
            showSection(1, true);
            return;
        }
        setEnabledPref(this, true);
        startForegroundService(new Intent(this, DropService.class));
    }

    // ================================================================ DYNAMIC

    private void buildDynamic() {
        // chủ đề
        LinearLayout c1 = GlassUi.card(this);
        c1.addView(GlassUi.title(this, "CHỦ ĐỀ"));
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        curTheme = IslandSettings.theme(this);
        themeTiles.clear();
        for (Themes.Theme t : Themes.all().values()) g.addView(themeTile(t));
        c1.addView(g);
        addCard(c1);

        // ánh sáng khi rảnh
        LinearLayout c2 = GlassUi.card(this);
        c2.addView(GlassUi.title(this, "ÁNH SÁNG KHI RẢNH"));
        String aura = IslandSettings.aura(this);
        String[][] names = {{"none", "Không"}, {"aurora", "Aurora"}, {"sunset", "Sunset"},
                {"ocean", "Ocean"}, {"neon", "Neon"}, {"frost", "Frost"}};
        LinearLayout r1 = new LinearLayout(this), r2 = new LinearLayout(this);
        auraChips.clear();
        for (int i = 0; i < names.length; i++) {
            String id = names[i][0];
            TextView chip = GlassUi.chip(this, names[i][1], PillView.AURAS.get(id), id.equals(aura), () -> {
                IslandSettings.put(this, "aura", id);
                changed();
                refreshAura(id);
            });
            chip.setTag(id);
            auraChips.add(chip);
            (i < 3 ? r1 : r2).addView(chip);
        }
        c2.addView(r1);
        c2.addView(r2);
        addCard(c2);

        // nhân vật
        addCard(characterCard());

        // hoạt ảnh
        LinearLayout c4 = GlassUi.card(this);
        c4.addView(GlassUi.title(this, "HOẠT ẢNH"));
        c4.addView(GlassUi.row(this, "Nảy lò xo", "Spring bounce — co giãn hơi nảy như chất lỏng",
                new GlassUi.Toggle(this, IslandSettings.bouncy(this), on -> { IslandSettings.put(this, "bouncy", on); changed(); })));
        c4.addView(GlassUi.row(this, "Tốc độ", null,
                GlassUi.segmented(this, new String[]{"Thường", "Nhanh"}, IslandSettings.fast(this) ? 1 : 0,
                        i -> { IslandSettings.put(this, "fast", i == 1); changed(); })));
        c4.addView(GlassUi.row(this, "Phản hồi sống", "Live response — mép dưới phồng theo nhạc",
                new GlassUi.Toggle(this, IslandSettings.reactive(this), on -> { IslandSettings.put(this, "reactive", on); changed(); })));
        c4.addView(GlassUi.row(this, "Sóng lỏng", "Liquid waves — viền gợn khi chạm, đổi bài, đổi chủ đề",
                new GlassUi.Toggle(this, IslandSettings.liquidWaves(this), on -> {
                    IslandSettings.put(this, "liquid_waves", on);
                    changed();
                    if (on && preview != null) preview.kickWave(5f);
                })));
        c4.addView(GlassUi.row(this, "Sóng theo nhạc", "Waves from the music",
                new GlassUi.Toggle(this, IslandSettings.musicWaves(this), on -> { IslandSettings.put(this, "music_waves", on); changed(); })));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(46));
        slp.topMargin = px(6);
        c4.addView(new GlassUi.Slider(this, "Độ mạnh sóng", 10, 100, IslandSettings.waveStrength(this), "%", v -> {
            IslandSettings.put(this, "wave_strength", v);
            changed();
            if (preview != null) preview.kickWave(4f);
        }), slp);
        addCard(c4);

        // nhạc & lời bài hát
        LinearLayout c6 = GlassUi.card(this);
        c6.addView(GlassUi.title(this, "NHẠC & LỜI BÀI HÁT"));
        c6.addView(GlassUi.row(this, "Lời bài hát (karaoke)", "Tự tìm lời trên lrclib.net — chỉ gửi tên bài + ca sĩ",
                new GlassUi.Toggle(this, IslandSettings.lyrics(this), on -> { IslandSettings.put(this, "lyrics", on); changed(); })));
        c6.addView(GlassUi.row(this, "Hiện lời trên đảo", "Đảo cao thêm một dòng, chữ sáng dần theo nhịp hát",
                new GlassUi.Toggle(this, IslandSettings.lyricsPill(this), on -> { IslandSettings.put(this, "lyrics_pill", on); changed(); })));
        addCard(c6);

        // thông báo hệ thống trên đảo (chuyển từ Atoll)
        LinearLayout c8 = GlassUi.card(this);
        c8.addView(GlassUi.title(this, "THÔNG BÁO TRÊN ĐẢO"));
        String[][] evs = {
                {"ev_privacy", "Đèn báo camera / micro", "Chấm xanh khi có app dùng camera, chấm cam khi dùng micro"},
                {"ev_headset", "Tai nghe kết nối", "🎧 Hiện tên tai nghe có dây / Bluetooth vừa kết nối"},
                {"ev_ringer", "Chế độ chuông", "🔕 Im lặng · 📳 Rung · 🔔 Đổ chuông"},
                {"ev_battery", "Pin yếu, sạc đầy", "🪫 Pin còn 20% / 10% · 🔋 Đã sạc đầy"},
                {"ev_alarm", "Báo thức sắp reo", "⏰ Hiện giờ báo thức trong 12 giờ tới ở góc phải lúc đảo rảnh"},
                {"ev_net", "Tốc độ mạng", "↓ Hiện tốc độ tải khi đang tải nặng (trên 300 KB/s)"},
                {"ev_call", "Cuộc gọi", "📞 Đổ chuông / đếm giờ cuộc gọi, chạm để về màn hình gọi (cần quyền điện thoại; không đọc số)"},
                {"ev_calendar", "Lịch hẹn", "📅 Báo cuộc hẹn còn 15 phút, 5 phút, lúc bắt đầu (cần quyền đọc lịch)"},
                {"ev_maps", "Dẫn đường Google Maps", "🧭 Mũi tên rẽ + khoảng cách; CHỈ đọc thông báo của Google Maps"}};
        for (String[] ev : evs) {
            c8.addView(GlassUi.row(this, ev[1], ev[2], new GlassUi.Toggle(this, SysEvents.on(this, ev[0]), on -> {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(ev[0], on).apply();
                // bật tính năng cần quyền: hỏi quyền ngay (từ chối thì tính năng không chạy, công tắc vẫn giữ)
                if (on && ev[0].equals("ev_call") && checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE}, 3);
                } else if (on && ev[0].equals("ev_calendar") && checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, 4);
                }
                if (DropService.instance != null) DropService.instance.applyFeatures();
            })));
        }
        addCard(c8);

        // bảng đảo: thứ tự + ẩn trang
        addCard(pageOrderCard());

        // hiệu năng
        LinearLayout c7 = GlassUi.card(this);
        c7.addView(GlassUi.title(this, "HIỆU NĂNG"));
        String[] powerSub = {
                "Ánh sáng & cảnh mùa đứng yên, nhạc 30 khung/giây — đảo gần như ngủ khi rảnh",
                "60 khung/giây khi có chuyển động — mượt mà nhẹ pin (khuyên dùng)",
                "120 khung/giây theo màn hình — mượt nhất, tốn pin hơn"};
        TextView powerHint = GlassUi.text(this, powerSub[IslandSettings.power(this)], 12.5f, GlassUi.FG3, false);
        LinearLayout powerSeg = GlassUi.segmented(this, new String[]{"Tiết kiệm", "Cân bằng", "Mượt nhất"}, IslandSettings.power(this), i -> {
            IslandSettings.put(this, "power", i);
            changed();
            powerHint.setText(powerSub[i]);
        });
        for (int i = 0; i < powerSeg.getChildCount(); i++) {   // 3 nút rộng bằng nhau, chữ một dòng
            TextView t = (TextView) powerSeg.getChildAt(i);
            t.setSingleLine(true);
            t.setPadding(px(4), px(8), px(4), px(8));
            t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        c7.addView(powerSeg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        powerHint.setPadding(px(4), px(8), 0, 0);
        c7.addView(powerHint);
        addCard(c7);

        // kích thước
        LinearLayout c5 = GlassUi.card(this);
        c5.addView(GlassUi.title(this, "KÍCH THƯỚC"));
        c5.addView(new GlassUi.Slider(this, "Độ rộng đảo", -40, 60, IslandSettings.widthExtra(this), " dp", v -> {
            IslandSettings.put(this, "width_extra", v);
            changed();
        }));
        c5.addView(GlassUi.row(this, "Bóng đổ", "Quầng tối mềm dưới viên đảo",
                new GlassUi.Toggle(this, IslandSettings.shadow(this), on -> { IslandSettings.put(this, "shadow", on); changed(); })));
        addCard(c5);
    }

    // ---- bảng đảo: kéo ≡ để đổi thứ tự trang, công tắc để ẩn / hiện

    private static final String[] PAGE_ICONS = {"♪", "☀", "⏱", "✎", "⧉", "⏰", "▦", "⚙", "⌂"};

    private View pageOrderCard() {
        LinearLayout card = GlassUi.card(this);
        card.addView(GlassUi.title(this, "BẢNG ĐẢO"));
        TextView hint = GlassUi.text(this, "Kéo ≡ để đổi thứ tự trang khi vuốt ngang, tắt công tắc để ẩn trang", 12.5f, GlassUi.FG3, false);
        hint.setPadding(0, 0, 0, px(6));
        card.addView(hint);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        java.util.Set<String> hid = new java.util.HashSet<>(PanelView.hiddenPages(this));
        String[] titles = PanelView.titles();
        for (int p : PanelView.fullOrder(this)) list.addView(pageRow(list, p, titles[p], !hid.contains(String.valueOf(p))));
        card.addView(list);
        return card;
    }

    private View pageRow(LinearLayout list, int page, String name, boolean on) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag(page);
        row.setPadding(px(8), px(6), px(4), px(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(14));
        bg.setColor(0x10FFFFFF);
        row.setBackground(bg);
        TextView icon = GlassUi.text(this, PAGE_ICONS[page], 16, Color.WHITE, false);
        icon.setGravity(Gravity.CENTER);
        row.addView(icon, new LinearLayout.LayoutParams(px(30), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(GlassUi.text(this, name, 15, GlassUi.FG, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(new GlassUi.Toggle(this, on, v -> {
            java.util.Set<String> hid = new java.util.HashSet<>(PanelView.hiddenPages(this));
            if (v) hid.remove(String.valueOf(page));
            else hid.add(String.valueOf(page));
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putStringSet("panel_hidden", hid).apply();
        }));
        TextView handle = GlassUi.text(this, "≡", 22, GlassUi.FG2, false);
        handle.setGravity(Gravity.CENTER);
        row.addView(handle, new LinearLayout.LayoutParams(px(44), px(40)));
        final float[] startY = new float[1];
        handle.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.getParent().requestDisallowInterceptTouchEvent(true);   // không để khung cuộn giành
                    startY[0] = e.getRawY();
                    row.setElevation(10 * dp);
                    bg.setColor(0x30FFFFFF);
                    row.animate().scaleX(1.03f).scaleY(1.03f).setDuration(140).start();
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = e.getRawY() - startY[0];
                    int idx = list.indexOfChild(row);
                    // đổi chỗ với hàng bên cạnh khi kéo quá nửa hàng đó (gỡ HÀNG BÊN CẠNH, không gỡ hàng đang giữ
                    // để không làm mất luồng chạm)
                    if (dy > 0 && idx < list.getChildCount() - 1) {
                        View next = list.getChildAt(idx + 1);
                        if (dy > next.getHeight() / 2f) {
                            list.removeView(next);
                            list.addView(next, idx);
                            startY[0] += next.getHeight();
                            dy -= next.getHeight();
                            next.setTranslationY(next.getHeight());
                            next.animate().translationY(0).setDuration(220).setInterpolator(easeOut).start();
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                    } else if (dy < 0 && idx > 0) {
                        View prev = list.getChildAt(idx - 1);
                        if (-dy > prev.getHeight() / 2f) {
                            list.removeView(prev);
                            list.addView(prev, idx);
                            startY[0] -= prev.getHeight();
                            dy += prev.getHeight();
                            prev.setTranslationY(-prev.getHeight());
                            prev.animate().translationY(0).setDuration(220).setInterpolator(easeOut).start();
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                    }
                    row.setTranslationY(dy);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    row.animate().translationY(0).scaleX(1f).scaleY(1f).setDuration(260)
                            .setInterpolator(new OvershootInterpolator(1.4f))
                            .withEndAction(() -> row.setElevation(0)).start();
                    bg.setColor(0x10FFFFFF);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < list.getChildCount(); i++) {
                        if (i > 0) sb.append(',');
                        sb.append(list.getChildAt(i).getTag());
                    }
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("panel_order", sb.toString()).apply();
                    return true;
                }
                default:
                    return false;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(4);
        row.setLayoutParams(lp);
        return row;
    }

    // ---- chọn chủ đề / ánh sáng / nhân vật: chỉ đổi viền & màu chữ, KHÔNG dựng lại cả trang (trước đây gây giật)

    private String curTheme;
    private final List<Object[]> themeTiles = new ArrayList<>();   // {id, tile, label}
    private final List<TextView> auraChips = new ArrayList<>();
    private final List<Object[]> charCells = new ArrayList<>();    // {id, cell, name}

    private void refreshThemes() {
        for (Object[] o : themeTiles) {
            boolean sel = o[0].equals(curTheme);
            ((View) o[1]).invalidate();
            TextView l = (TextView) o[2];
            l.setTextColor(sel ? Color.WHITE : GlassUi.FG2);
            l.setTypeface(android.graphics.Typeface.create(sel ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL));
        }
    }

    private void refreshAura(String id) {
        for (TextView c : auraChips) {
            boolean sel = id.equals(c.getTag());
            c.setTextColor(sel ? GlassUi.FG : GlassUi.FG2);
            GradientDrawable bg = (GradientDrawable) c.getBackground();
            bg.setColor(sel ? 0x33FFFFFF : 0x00000000);
        }
    }

    private void styleCharCell(LinearLayout cell, TextView name, boolean sel) {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                sel ? new int[]{0x40FFFFFF, 0x22FFFFFF} : new int[]{0x16FFFFFF, 0x08FFFFFF});
        bg.setCornerRadius(px(16));
        if (sel) bg.setStroke(px(1.5f), GlassUi.BLUE);
        cell.setBackground(bg);
        name.setTextColor(sel ? Color.WHITE : GlassUi.FG2);
    }

    /** Ô chủ đề như lưới Themes của Atoll: nền màu đảo (cảnh mùa thật), viên thuốc nhỏ + chấm màu nhấn. */
    private View themeTile(Themes.Theme t) {
        boolean sel = t.id.equals(curTheme);
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(px(4), px(4), px(4), px(10));
        View tile = new View(this) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF r = new RectF();
            final android.graphics.Path clip = new android.graphics.Path();
            android.graphics.Shader liquid;
            float liquidW;

            @Override
            protected void onDraw(Canvas c) {
                float w = getWidth(), h = getHeight(), rad = 14 * dp;
                r.set(0, 0, w, h);
                clip.reset();
                clip.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                p.setStyle(Paint.Style.FILL);
                p.setColor(t.glass == Themes.GLASS_LIQUID ? 0xFF14141C : t.previewBg());
                c.drawRect(r, p);
                if (t.glass == Themes.GLASS_LIQUID) {
                    if (liquid == null || liquidW != w) {
                        liquid = new android.graphics.LinearGradient(0, 0, w, h, 0x40B9A4FF, 0x105AC8FA, android.graphics.Shader.TileMode.CLAMP);
                        liquidW = w;
                    }
                    p.setShader(liquid);
                    c.drawRect(r, p);
                    p.setShader(null);
                }
                if (t.scene != Themes.SCENE_NONE) Seasons.drawPreview(c, t.scene, r, dp);
                c.restore();
                // viên thuốc nhỏ 46×14, chấm 5
                float pw = 46 * dp, ph = 14 * dp;
                r.set((w - pw) / 2, 8 * dp, (w + pw) / 2, 8 * dp + ph);
                p.setColor(t.dark ? 0xFF000000 : Themes.mix(t.island, Color.WHITE, 0.86f));
                c.drawRoundRect(r, 7 * dp, 7 * dp, p);
                if (t.dark) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(0.6f * dp);
                    p.setColor(0x40FFFFFF);
                    c.drawRoundRect(r, 7 * dp, 7 * dp, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setColor(t.accent);
                c.drawCircle(r.left + 7 * dp + 2.5f * dp, r.centerY(), 2.5f * dp, p);
                // viền: theme đang chọn = màu nhấn, còn lại xám mờ
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * dp);
                p.setColor(t.id.equals(curTheme) ? t.accent : 0x30808080);
                r.set(dp, dp, w - dp, h - dp);
                c.drawRoundRect(r, rad, rad, p);
            }
        };
        cell.addView(tile, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(58)));
        TextView label = GlassUi.text(this, t.name, 12.5f, sel ? Color.WHITE : GlassUi.FG2, sel);
        label.setPadding(px(2), px(6), 0, 0);
        cell.addView(label);
        themeTiles.add(new Object[]{t.id, tile, label});
        cell.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(320)
                            .setInterpolator(new OvershootInterpolator(2f)).start()).start();
            IslandSettings.put(this, "theme", t.id);
            IslandSettings.put(this, "aura", t.aura);   // như Atoll: chủ đề đặt luôn ánh sáng đi kèm
            changed();
            curTheme = t.id;
            refreshThemes();
            refreshAura(t.aura);
        });
        GridLayout.LayoutParams glp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f));
        glp.width = 0;
        cell.setLayoutParams(glp);
        return cell;
    }

    // ---------------------------------------------------------------- nhân vật (lưới động, 30 fps chung)

    private final List<View> tiles = new ArrayList<>();
    private final Characters.State tileState = new Characters.State();
    private boolean ticking;
    private long startNs;

    private final Choreographer.FrameCallback tick = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long now) {
            if (section != 0 || isFinishing() || tiles.isEmpty()) {
                ticking = false;
                return;
            }
            if (startNs == 0) startNs = now;
            tileState.t = (now - startNs) / 1e9f;
            float bl = tileState.t % 4f;
            tileState.blink = bl < 0.11f ? 1f - bl / 0.11f : 0f;
            tileState.lookX = (float) Math.sin(tileState.t * 0.7) * 0.6f;
            tileState.lookY = (float) Math.sin(tileState.t * 0.5) * 0.3f;
            for (View v : tiles) v.invalidate();
            Choreographer.getInstance().postFrameCallbackDelayed(this, 33);
        }
    };

    private View characterCard() {
        LinearLayout c1 = GlassUi.card(this);
        c1.addView(GlassUi.title(this, "NHÂN VẬT"));
        GridLayout g = new GridLayout(this);
        g.setColumnCount(4);
        tiles.clear();
        charCells.clear();
        tileState.greet = -1;
        String cur = character(this);
        for (Characters.Ch ch : Characters.all().values()) {
            boolean sel = ch.id.equals(cur);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(px(3), px(6), px(3), px(8));
            View art = new View(this) {
                @Override
                protected void onDraw(Canvas c) {
                    float s = Math.min(getWidth() / 34f, getHeight() / 26f);
                    float left = (getWidth() - 30 * s) / 2f, top = (getHeight() - 22 * s) / 2f + 2 * s;
                    Characters.setInk(Color.WHITE, Color.BLACK);
                    Characters.draw(c, ch, left, top, s, tileState, 255);
                }
            };
            tiles.add(art);
            cell.addView(art, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(40)));
            TextView n = GlassUi.text(this, ch.name, 11, sel ? Color.WHITE : GlassUi.FG2, sel);
            n.setGravity(Gravity.CENTER);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(n);
            styleCharCell(cell, n, sel);
            charCells.add(new Object[]{ch.id, cell, n});
            cell.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("character", ch.id).apply();
                IslandSettings.markSynced(this, "character");
                if (DropService.instance != null) DropService.instance.applyCharacter();
                changed();
                for (Object[] o : charCells) styleCharCell((LinearLayout) o[1], (TextView) o[2], o[0].equals(ch.id));
                v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80)
                        .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(300)
                                .setInterpolator(new OvershootInterpolator(2.2f)).start()).start();
            });
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f));
            glp.width = 0;
            glp.setMargins(px(3), px(3), px(3), px(3));
            cell.setLayoutParams(glp);
            g.addView(cell);
        }
        c1.addView(g);
        if (!ticking) {
            ticking = true;
            Choreographer.getInstance().postFrameCallback(tick);
        }
        return c1;
    }

    // ================================================================ TRỢ NĂNG

    private void buildAccessibility() {
        tiles.clear();
        shownPerms = permSignature();
        LinearLayout c1 = GlassUi.card(this);
        c1.addView(GlassUi.title(this, "KÉO THẢ & GỬI"));
        c1.addView(GlassUi.row(this, "Khay kéo thả", "Kéo ảnh / chữ lên chỗ camera rồi thả vào app",
                new GlassUi.Toggle(this, isEnabled(this) && DropService.running, on -> {
                    if (on) ensureService();
                    else {
                        setEnabledPref(this, false);
                        stopService(new Intent(this, DropService.class));
                    }
                })));
        c1.addView(GlassUi.row(this, "App trong khay chia sẻ", "Ghim lên đầu hoặc ẩn bớt app",
                GlassUi.pillButton(this, "Chọn", 0x33FFFFFF, () -> startActivity(new Intent(this, AppPickerActivity.class)))));
        c1.addView(GlassUi.row(this, "App mở nhanh trên đảo", "Hiện trong tab Ứng dụng của đảo",
                GlassUi.pillButton(this, "Chọn", 0x33FFFFFF, () -> startActivity(
                        new Intent(this, AppPickerActivity.class).putExtra(AppPickerActivity.EXTRA_LAUNCHER, true)))));
        addCard(c1);

        LinearLayout c2 = GlassUi.card(this);
        c2.addView(GlassUi.title(this, "ỨNG DỤNG NGÂN HÀNG"));
        c2.addView(GlassUi.row(this, "Tự tắt khi mở app ngân hàng",
                "Mở app trong danh sách là tự tạm tắt Trợ năng 5 phút, đảo báo cho bạn biết",
                new GlassUi.Toggle(this, BankApps.auto(this), on ->
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("bank_auto", on).apply())));
        c2.addView(GlassUi.row(this, "Danh sách app ngân hàng", BankApps.get(this).size() + " app đang chọn",
                GlassUi.pillButton(this, "Chọn", 0x33FFFFFF, () -> startActivity(
                        new Intent(this, AppPickerActivity.class).putExtra(AppPickerActivity.EXTRA_BANK, true)))));
        c2.addView(GlassUi.row(this, "Tắt Trợ năng 5 phút", "Cho app đòi tắt Trợ năng (vd MB Bank), tự bật lại sau 5 phút",
                GlassUi.pillButton(this, "Tắt", 0xFF3A2A10, () -> {
                    if (DropService.instance != null) DropService.instance.pauseAccessibility();
                })));
        addCard(c2);

        addCard(homeCard());
        addCard(syncCard());

        LinearLayout c3 = GlassUi.card(this);
        c3.addView(GlassUi.title(this, "QUYỀN"));
        boolean overlay = Settings.canDrawOverlays(this);
        String en = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean a11y = en != null && en.contains(getPackageName() + "/");
        String nl = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        boolean media = nl != null && nl.contains(getPackageName() + "/");
        boolean images = checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
        boolean notif = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        boolean battery = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        perm(c3, "Hiển thị trên ứng dụng khác", "Bắt buộc: để vẽ đảo và khay", overlay, () -> startActivity(
                new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        perm(c3, "Trợ năng", a11y && !ViewerWatcher.connected ? "Đang bị hệ thống ngắt — bật lại"
                        : "Giữ ảnh đang xem, thẻ Đã sao chép, chạm đảo trúng hơn", a11y && ViewerWatcher.connected,
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        perm(c3, "Nhạc trên đảo", "Truy cập thông báo — chỉ đọc bài đang phát", media,
                () -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        perm(c3, "Đọc ảnh", "Tìm đúng ảnh đang xem trong Thư viện", images,
                () -> requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES}, 2));
        perm(c3, "Thông báo", "Hẹn giờ, nút tắt Trợ năng 5 phút", notif,
                () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1));
        perm(c3, "Chạy nền không giới hạn", "Để HiOS không tắt đảo", battery, () -> {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException ex) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        addCard(c3);

        LinearLayout c4 = GlassUi.card(this);
        c4.addView(GlassUi.title(this, "CÀI ĐẶT NHANH"));
        c4.addView(GlassUi.row(this, "Ô \"Trợ năng đảo\"", "Tắt 5 phút / bật lại từ thanh thông báo",
                GlassUi.pillButton(this, "Thêm", 0x33FFFFFF, () -> requestTile(A11yTile.class, "Trợ năng đảo"))));
        c4.addView(GlassUi.row(this, "Ô \"Đảo luôn hiện\"", "Bật / tắt viên đảo",
                GlassUi.pillButton(this, "Thêm", 0x33FFFFFF, () -> requestTile(IslandTile.class, "Đảo luôn hiện"))));
        addCard(c4);
    }

    // ---- nhà thông minh (HomeLink) & đồng bộ GitHub (GitSync)

    /** Ô nhập kiểu kính; secret = hiện dấu chấm (mật khẩu / mã). */
    private android.widget.EditText field(String hint, String value, boolean secret) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextSize(14.5f);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(GlassUi.FG3);
        e.setPadding(px(14), px(10), px(14), px(10));
        if (secret) e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(14));
        bg.setColor(0x1FFFFFFF);
        bg.setStroke(px(1), 0x2EFFFFFF);
        e.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(6);
        e.setLayoutParams(lp);
        return e;
    }

    /** Dòng trạng thái tự cập nhật mỗi giây khi đang hiện. */
    private TextView statusLine(java.util.function.Supplier<String> src) {
        TextView t = GlassUi.text(this, src.get(), 12.5f, GlassUi.FG2, false);
        t.setPadding(px(2), px(8), 0, 0);
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (!t.isAttachedToWindow()) return;
                t.setText(src.get());
                t.postDelayed(this, 1000);
            }
        };
        t.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { v.post(r); }
            @Override public void onViewDetachedFromWindow(View v) { v.removeCallbacks(r); }
        });
        return t;
    }

    private View homeCard() {
        LinearLayout c = GlassUi.card(this);
        c.addView(GlassUi.title(this, "NHÀ THÔNG MINH"));
        c.addView(GlassUi.text(this, "Thông báo từ HomeGlass hiện lên đảo ngay lập tức (máy chủ MQTT của nhà, tài khoản chỉ đọc). "
                + "Báo động đè lên nhạc, chạm đảo để tắt.", 12.5f, GlassUi.FG3, false));
        GlassUi.Toggle on = new GlassUi.Toggle(this, HomeLink.enabled(this), v -> { });
        c.addView(GlassUi.row(this, "Thông báo nhà", null, on));
        android.widget.EditText host = field("Máy chủ MQTT (vd xxxx.emqxsl.com)", HomeLink.host(this), false);
        android.widget.EditText user = field("Tài khoản (island)", HomeLink.user(this), false);
        android.widget.EditText pass = field(HomeLink.hasPassword(this) ? "Mật khẩu (đã lưu — để trống nếu giữ)" : "Mật khẩu", "", true);
        c.addView(host);
        c.addView(user);
        c.addView(pass);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(statusLine(HomeLink::statusText), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(GlassUi.pillButton(this, "Lưu", GlassUi.BLUE, () -> {
            String pw = pass.getText().toString();
            HomeLink.save(this, on.isOn(), host.getText().toString(),
                    user.getText().toString().isEmpty() ? "island" : user.getText().toString(),
                    pw.isEmpty() ? null : pw);
            pass.setText("");
            pass.setHint(HomeLink.hasPassword(this) ? "Mật khẩu (đã lưu — để trống nếu giữ)" : "Mật khẩu");
            if (on.isOn()) ensureService();
            if (DropService.instance != null) DropService.instance.applyHomeLink();
        }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = px(8);
        c.addView(row, rlp);

        // điều khiển đèn (tuỳ chọn): tài khoản RIÊNG có quyền gửi lệnh, khác tài khoản chỉ đọc "island"
        GlassUi.Toggle ctl = new GlassUi.Toggle(this, getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("hg_ctl", false), v -> { });
        c.addView(GlassUi.row(this, "Điều khiển đèn trong bảng đảo",
                "Thêm trang \"Nhà\" để bật / tắt đèn. Cần tài khoản MQTT có quyền gửi hg/dev/+/set", ctl));
        android.widget.EditText cuser = field("Tài khoản điều khiển", HomeLink.controlUser(this), false);
        android.widget.EditText cpass = field(HomeLink.hasControlPassword(this) ? "Mật khẩu điều khiển (đã lưu — để trống nếu giữ)" : "Mật khẩu điều khiển", "", true);
        c.addView(cuser);
        c.addView(cpass);
        TextView saveCtl = GlassUi.pillButton(this, "Lưu điều khiển", 0x33FFFFFF, () -> {
            String pw = cpass.getText().toString();
            HomeLink.saveControl(this, ctl.isOn(), cuser.getText().toString(), pw.isEmpty() ? null : pw);
            cpass.setText("");
            cpass.setHint(HomeLink.hasControlPassword(this) ? "Mật khẩu điều khiển (đã lưu — để trống nếu giữ)" : "Mật khẩu điều khiển");
            if (DropService.instance != null) DropService.instance.applyHomeLink();
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = px(8);
        slp.gravity = Gravity.END;
        c.addView(saveCtl, slp);
        return c;
    }

    private View syncCard() {
        LinearLayout c = GlassUi.card(this);
        c.addView(GlassUi.title(this, "ĐỒNG BỘ GITHUB (VỚI ATOLL)"));
        c.addView(GlassUi.text(this, "Ghi chú, nhắc nhở, chủ đề dùng chung với Atoll trên máy tính qua 1 kho GitHub riêng tư. "
                + "Dữ liệu trên GitHub không mã hoá. Mã: fine-grained token, chỉ kho đó, quyền Contents đọc + ghi.", 12.5f, GlassUi.FG3, false));
        GlassUi.Toggle on = new GlassUi.Toggle(this, GitSync.enabled(this), v -> { });
        c.addView(GlassUi.row(this, "Đồng bộ", null, on));
        GlassUi.Toggle clips = new GlassUi.Toggle(this, GitSync.clipsOn(this), v -> { });
        c.addView(GlassUi.row(this, "Gồm cả bộ nhớ tạm", "Mặc định tắt — có thể chứa thông tin nhạy cảm", clips));
        android.widget.EditText owner = field("Chủ kho (tên GitHub)", GitSync.owner(this), false);
        android.widget.EditText repo = field("Tên kho (vd island-sync)", GitSync.repo(this), false);
        android.widget.EditText token = field(GitSync.hasToken(this) ? "Mã GitHub (đã lưu — để trống nếu giữ)" : "Mã GitHub (github_pat_…)", "", true);
        c.addView(owner);
        c.addView(repo);
        c.addView(token);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(statusLine(() -> GitSync.statusText(this)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(GlassUi.pillButton(this, "Lưu & đồng bộ", GlassUi.BLUE, () -> {
            String tk = token.getText().toString();
            GitSync.save(this, on.isOn(), owner.getText().toString(), repo.getText().toString(), tk.isEmpty() ? null : tk, clips.isOn());
            token.setText("");
            token.setHint(GitSync.hasToken(this) ? "Mã GitHub (đã lưu — để trống nếu giữ)" : "Mã GitHub (github_pat_…)");
            if (on.isOn()) GitSync.requestNow(this);
        }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = px(8);
        c.addView(row, rlp);
        return c;
    }

    private void perm(LinearLayout card, String name, String sub, boolean ok, Runnable grant) {
        View right;
        if (ok) {
            TextView t = GlassUi.text(this, "✓", 17, GlassUi.GREEN, true);
            t.setPadding(px(10), 0, px(6), 0);
            right = t;
        } else {
            right = GlassUi.pillButton(this, "Cấp", GlassUi.BLUE, grant);
        }
        card.addView(GlassUi.row(this, name, sub, right));
    }

    private void requestTile(Class<?> tile, String label) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        android.app.StatusBarManager sbm = getSystemService(android.app.StatusBarManager.class);
        sbm.requestAddTileService(new android.content.ComponentName(this, tile), label,
                android.graphics.drawable.Icon.createWithResource(this,
                        tile == A11yTile.class ? R.drawable.ic_tile_a11y : R.drawable.ic_tile_island),
                getMainExecutor(), r -> L.i(this, "Thêm ô " + label + ": kết quả " + r));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (DropService.instance != null) DropService.instance.applyFeatures();   // vừa cấp quyền cuộc gọi / lịch
        if (section == 1) showSection(1, false);
    }
}
