package vn.islanddrop;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lời bài hát karaoke từ LRCLIB (lrclib.net, miễn phí, không cần tài khoản) — chuyển từ Atoll
 * (Services/LyricsService.cs). Chỉ gửi TÊN BÀI, CA SĨ, ALBUM, THỜI LƯỢNG; không gửi gì khác.
 * Thứ tự tra: /api/get (khớp chính xác + thời lượng) → /api/search theo tên + ca sĩ chính →
 * /api/search?q= → /api/search theo tên (chỉ nhận khi ca sĩ khớp lỏng). Chọn bản tốt nhất:
 * lệch ≤ 2 s, có đồng bộ > lời thường > nhạc không lời. Bộ nhớ đệm 24 bài, bị 429 thì nghỉ 60 s.
 */
final class Lyrics {

    private Lyrics() {}

    static final int NONE = 0, LOADING = 1, SYNCED = 2, PLAIN = 3, INSTRUMENTAL = 4;

    /** Kết quả bất biến cho 1 bài. times rỗng = lời không đồng bộ. */
    static final class Result {
        final int status;
        final long[] times;
        final String[] lines;

        Result(int status, long[] times, String[] lines) {
            this.status = status;
            this.times = times;
            this.lines = lines;
        }

        /** Dòng đang hát tại pos (ms, đã cộng 200 ms như Atoll); -1 nếu chưa tới dòng đầu. */
        int lineAt(long pos) {
            if (times.length == 0) return -1;
            int lo = 0, hi = times.length - 1, ans = -1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (times[mid] <= pos) {
                    ans = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            return ans;
        }

        /** Tiến độ 0..1 trong dòng i (để tô màu phần đã hát). */
        float progress(int i, long pos) {
            if (i < 0 || i >= times.length) return 0f;
            long end = i + 1 < times.length ? times[i + 1] : times[i] + 5000;
            long len = Math.max(400, Math.min(end - times[i], 12000));
            return Math.max(0f, Math.min(1f, (pos - times[i]) / (float) len));
        }
    }

    private static final Result EMPTY = new Result(NONE, new long[0], new String[0]);
    private static final Result LOADING_R = new Result(LOADING, new long[0], new String[0]);

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lyrics");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, Result> CACHE = new LinkedHashMap<String, Result>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Result> e) {
            return size() > 24;
        }
    };

    private static volatile String currentKey;
    private static volatile Result current = EMPTY;
    private static long backoffUntil;
    /** Gọi khi có lời mới (trên luồng chính). */
    static Runnable listener;

    static Result current() {
        return current;
    }

    /** Bài đang phát đổi: tra lời (nền), dùng cache nếu có. Gọi trên luồng chính. */
    static void track(MediaState m, boolean enabled) {
        if (!enabled || m == null || TextUtils.isEmpty(m.title)) {
            currentKey = null;
            set(EMPTY);
            return;
        }
        // "[Tama]" trong tiêu đề (SoundCloud, YouTube) thường là ca sĩ gốc: giữ làm ca sĩ dự phòng
        List<String> hints = new ArrayList<>();
        Matcher bm = BRACKET.matcher(m.title);
        while (bm.find()) {
            String h = bm.group(1).trim();
            if (!h.isEmpty() && h.length() <= 40 && !NOISE_WORD.matcher(h).find()) hints.add(h);
        }
        String title = cleanTitle(m.title);
        String artist = cleanArtist(m.artist);
        // YouTube: "Ca sĩ - Tên bài" trong tiêu đề, ca sĩ là tên kênh
        int dash = title.indexOf(" - ");
        if (dash > 0 && (artist.isEmpty() || m.pkg.contains("youtube") || title.toLowerCase(Locale.ROOT)
                .startsWith(artist.toLowerCase(Locale.ROOT)))) {
            artist = cleanArtist(title.substring(0, dash));
            title = cleanTitle(title.substring(dash + 3));
        }
        long durS = m.duration > 0 ? Math.round(m.duration / 1000.0) : 0;
        String key = (title + "|" + artist).toLowerCase(Locale.ROOT);
        if (key.equals(currentKey)) return;
        currentKey = key;
        Result cached;
        synchronized (CACHE) {
            cached = CACHE.get(key);
        }
        if (cached != null) {
            set(cached);
            return;
        }
        set(LOADING_R);
        final String ft = title, fa = artist, album = m.album;
        IO.execute(() -> {
            Result r = fetch(ft, fa, album, durS, hints);
            if (r != null) {
                synchronized (CACHE) {
                    CACHE.put(key, r);
                }
            }
            MAIN.post(() -> {
                if (!key.equals(currentKey)) return;
                if (r == null) {
                    // lỗi mạng / bị giới hạn: KHÔNG nhớ là "không có lời"; lần nhạc đổi trạng thái sau thử lại
                    currentKey = null;
                    set(EMPTY);
                } else {
                    set(r);
                }
            });
        });
    }

    private static void set(Result r) {
        current = r;
        if (listener != null) listener.run();
    }

    // ---------------------------------------------------------------- mạng

    /** @return kết quả (EMPTY = thật sự không có lời), hoặc null nếu lỗi mạng / bị giới hạn (thử lại sau). */
    private static Result fetch(String title, String artist, String album, long durS, List<String> hints) {
        if (SystemClock.elapsedRealtime() < backoffUntil) return null;
        try {
            String main = mainArtist(artist);
            // 1) khớp chính xác
            if (!artist.isEmpty() && durS > 0) {
                String q = "track_name=" + enc(title) + "&artist_name=" + enc(artist) + "&duration=" + durS
                        + (TextUtils.isEmpty(album) ? "" : "&album_name=" + enc(album));
                String body = get("https://lrclib.net/api/get?" + q);
                if (body != null) {
                    Result r = toResult(new JSONObject(body));
                    if (r.status != NONE) return r;
                }
            }
            // 2) tìm theo tên + ca sĩ chính
            Result r = best(get("https://lrclib.net/api/search?track_name=" + enc(title)
                    + (main.isEmpty() ? "" : "&artist_name=" + enc(main))), durS, null);
            if (r.status != NONE) return r;
            // 3) tìm tự do
            r = best(get("https://lrclib.net/api/search?q=" + enc((main + " " + title).trim())), durS, null);
            if (r.status != NONE) return r;
            // 4) chỉ tên bài, nhận khi ca sĩ khớp lỏng
            if (!main.isEmpty()) {
                r = best(get("https://lrclib.net/api/search?track_name=" + enc(title)), durS, main);
                if (r.status != NONE) return r;
            }
            // 5) ca sĩ trong ngoặc vuông của tiêu đề ("… [Tama]")
            for (String h : hints) {
                String body = get("https://lrclib.net/api/search?track_name=" + enc(title) + "&artist_name=" + enc(mainArtist(h)));
                r = best(body, durS, null);                       // khớp thời lượng ±2 s
                if (r.status != NONE) return r;
                r = best(body, durS, null, 8, title);             // bản remix dài hơn chút: ±8 s, tên phải khớp
                if (r.status != NONE) return r;
            }
            // 6) nới thời lượng ±8 s nhưng tên bài phải khớp (bản tải lại / thêm đoạn im lặng)
            r = best(get("https://lrclib.net/api/search?q=" + enc((main + " " + title).trim())), durS, null, 8, title);
            if (r.status != NONE) return r;
        } catch (RateLimited e) {
            L.d("Lời bài hát: bị giới hạn tần suất (429), nghỉ 60 s");
            backoffUntil = SystemClock.elapsedRealtime() + 60_000;
            return null;
        } catch (Exception e) {
            L.d("Lời bài hát: lỗi " + e.getClass().getSimpleName());
            return null;
        }
        return EMPTY;
    }

    private static Result best(String body, long durS, String needArtist) throws Exception {
        return best(body, durS, needArtist, 2, null);
    }

    /** tol: lệch thời lượng tối đa (s); needTitle != null: tên bài phải khớp (bỏ dấu, bỏ ký tự lạ). */
    private static Result best(String body, long durS, String needArtist, int tol, String needTitle) throws Exception {
        if (body == null) return EMPTY;
        JSONArray a = new JSONArray(body);
        JSONObject pick = null;
        int bestScore = -1;
        for (int i = 0; i < a.length() && i < 25; i++) {
            JSONObject o = a.getJSONObject(i);
            if (needArtist != null && !looseMatch(o.optString("artistName"), needArtist)) continue;
            if (needTitle != null && !norm(o.optString("trackName")).equals(norm(needTitle))) continue;
            double d = o.optDouble("duration", 0);
            if (durS > 0 && d > 0 && Math.abs(d - durS) > tol) continue;
            int score = !o.isNull("syncedLyrics") && !o.optString("syncedLyrics").isEmpty() ? 3
                    : !o.isNull("plainLyrics") && !o.optString("plainLyrics").isEmpty() ? 2
                    : o.optBoolean("instrumental") ? 1 : 0;
            if (score > bestScore) {
                bestScore = score;
                pick = o;
            }
        }
        return pick == null ? EMPTY : toResult(pick);
    }

    private static Result toResult(JSONObject o) {
        String synced = o.isNull("syncedLyrics") ? "" : o.optString("syncedLyrics");
        if (!synced.isEmpty()) {
            Result r = parseLrc(synced);
            if (r.lines.length > 0) return r;
        }
        String plain = o.isNull("plainLyrics") ? "" : o.optString("plainLyrics");
        if (!plain.isEmpty()) {
            List<String> ls = new ArrayList<>();
            for (String s : plain.split("\n")) if (!s.trim().isEmpty()) ls.add(s.trim());
            return new Result(PLAIN, new long[0], ls.toArray(new String[0]));
        }
        if (o.optBoolean("instrumental")) return new Result(INSTRUMENTAL, new long[0], new String[0]);
        return EMPTY;
    }

    private static final Pattern TAG = Pattern.compile("\\[(\\d+):(\\d+(?:[.:]\\d+)?)\\]");
    private static final Pattern OFFSET = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\]", Pattern.CASE_INSENSITIVE);

    static Result parseLrc(String lrc) {
        long offset = 0;
        Matcher om = OFFSET.matcher(lrc);
        if (om.find()) {
            try {
                offset = Long.parseLong(om.group(1));
            } catch (NumberFormatException ignored) {
                // bỏ qua
            }
        }
        List<long[]> idx = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (String raw : lrc.split("\n")) {
            Matcher m = TAG.matcher(raw);
            int end = 0;
            List<Long> ts = new ArrayList<>();
            while (m.find() && m.start() == end) {
                long min = Long.parseLong(m.group(1));
                double sec = Double.parseDouble(m.group(2).replace(':', '.'));
                ts.add(min * 60_000 + Math.round(sec * 1000) - offset);
                end = m.end();
            }
            if (ts.isEmpty()) continue;
            String text = raw.substring(end).trim();
            for (long t : ts) {
                idx.add(new long[]{t, texts.size()});
                texts.add(text);
            }
        }
        idx.sort((x, y) -> Long.compare(x[0], y[0]));
        // bỏ dòng trống liên tiếp (giữ 1 dòng trống làm "♪" nghỉ)
        List<Long> times = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        for (long[] e : idx) {
            String s = texts.get((int) e[1]);
            if (s.isEmpty() && !lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) continue;
            times.add(e[0]);
            lines.add(s);
        }
        long[] ta = new long[times.size()];
        for (int i = 0; i < ta.length; i++) ta[i] = times.get(i);
        return new Result(ta.length > 0 ? SYNCED : NONE, ta, lines.toArray(new String[0]));
    }

    private static final class RateLimited extends Exception {}

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "IslandDrop");   // tên chung, không kèm thông tin cá nhân
        try {
            int code = c.getResponseCode();
            if (code == 429) throw new RateLimited();
            if (code != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 2_000_000) break;
                }
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    // ---------------------------------------------------------------- làm sạch tên

    private static final Pattern NOISE = Pattern.compile(
            "\\s*[\\(\\[【](official|lyric|lyrics|audio|video|mv|m/v|visualizer|live|hd|4k|remaster|remastered|"
                    + "explicit|clean|prod\\.|feat\\.|ft\\.|with |from |karaoke|vietsub|engsub|lời|loi)[^\\)\\]】]*[\\)\\]】]",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern BRACKET = Pattern.compile("[\\[【]([^\\]】]*)[\\]】]");
    private static final Pattern NOISE_WORD = Pattern.compile(
            "(?i)official|lyric|audio|video|mv|remix|cover|beat|ver|version|live|hd|4k|karaoke|vietsub|engsub|speed|slowed|lofi|lo-fi|nightcore|8d|tiktok|prod");

    static String cleanTitle(String s) {
        if (s == null) return "";
        s = NOISE.matcher(s).replaceAll("");
        s = BRACKET.matcher(s).replaceAll(" ");   // mọi [..] / 【..】: thẻ remix, tên kênh, ca sĩ
        s = s.replaceAll("(?i)\\s*\\([^)]*(remix|cover|beat|ver\\.?|version|speed ?up|slowed|lofi|lo-fi|nightcore|8d|tiktok)[^)]*\\)", "");
        s = s.replaceAll("(?i)\\s+(feat\\.?|ft\\.?)\\s+.*$", "");
        int bar = s.indexOf(" | ");
        if (bar > 0) s = s.substring(0, bar);
        s = s.replaceAll("(?i)\\s*-\\s*(remaster(ed)?( \\d{4})?|\\d{4} remaster|single version|radio edit)\\s*$", "");
        return s.replaceAll("\\s+", " ").trim();
    }

    static String cleanArtist(String s) {
        if (s == null) return "";
        s = s.replaceAll("(?i)\\s*-\\s*topic$", "").replaceAll("(?i)\\s*vevo$", "")
                .replaceAll("(?i)\\s*(official)$", "");
        return s.replaceAll("\\s+", " ").trim();
    }

    /** Ca sĩ chính: cắt ở "," "&" " x " "feat". */
    static String mainArtist(String a) {
        if (a == null) return "";
        String s = a.split("(?i)\\s*(,|&| x | feat\\.? | ft\\.? | và )\\s*")[0];
        return s.trim();
    }

    private static boolean looseMatch(String a, String b) {
        String x = norm(a), y = norm(b);
        return !x.isEmpty() && !y.isEmpty() && (x.contains(y) || y.contains(x));
    }

    private static String norm(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('đ', 'd');
        return n.replaceAll("[^a-z0-9]", "");
    }
}
