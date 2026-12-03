package vn.islanddrop;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ghi chú, lịch sử bộ nhớ tạm (30 mục) và nhắc nhở — lưu JSON trong máy, không gửi đi đâu.
 * Chuyển từ Atoll (Services/NotesService.cs, ClipboardHistory.cs, Reminders.cs).
 */
final class Store {

    private Store() {}

    static final class Item {
        final long id, time;     // time: lúc tạo (ghi chú/clip) hoặc lúc nhắc (nhắc nhở)
        final String text;
        /** Mã chung khi đồng bộ (GitSync): mục tạo trên máy này = String.valueOf(id); mục từ Atoll giữ mã gốc. */
        String gid;
        /** Lần sửa cuối (ms). Mục cũ chưa có thì = time. */
        long updated;
        /** Đã xoá: "bia mộ" giữ 30 ngày để máy kia xoá theo; không hiện ra danh sách. */
        boolean deleted;

        Item(long id, long time, String text) {
            this.id = id;
            this.time = time;
            this.text = text;
            this.gid = String.valueOf(id);
            this.updated = System.currentTimeMillis();
        }
    }

    static final String NOTES = "notes_json", CLIPS = "clips_json", REMINDERS = "reminders_json";
    static final int MAX_CLIPS = 30;
    private static final long TOMBSTONE_MS = 30L * 86_400_000L;

    // ---------------------------------------------------------------- chung

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    /** Toàn bộ mục kể cả bia mộ (cho GitSync). */
    static List<Item> loadAll(Context c, String key) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item(o.getLong("id"), o.getLong("t"), o.getString("x"));
                it.gid = o.optString("g", String.valueOf(it.id));
                it.updated = o.optLong("u", it.time);
                it.deleted = o.optBoolean("d", false);
                out.add(it);
            }
        } catch (Exception ignored) {
            // hỏng thì coi như rỗng
        }
        return out;
    }

    /** Chỉ mục còn hiện (không gồm bia mộ). */
    private static List<Item> load(Context c, String key) {
        List<Item> out = loadAll(c, key);
        for (int i = out.size() - 1; i >= 0; i--) if (out.get(i).deleted) out.remove(i);
        return out;
    }

    /** Lưu toàn bộ (bia mộ quá 30 ngày thì bỏ hẳn). sync = true: hẹn GitSync đồng bộ sau 10 s. */
    static void saveAll(Context c, String key, List<Item> items, boolean sync) {
        JSONArray a = new JSONArray();
        long now = System.currentTimeMillis();
        try {
            for (Item it : items) {
                if (it.deleted && now - it.updated > TOMBSTONE_MS) continue;
                JSONObject o = new JSONObject().put("id", it.id).put("t", it.time).put("x", it.text)
                        .put("u", it.updated);
                if (!it.gid.equals(String.valueOf(it.id))) o.put("g", it.gid);
                if (it.deleted) o.put("d", true);
                a.put(o);
            }
        } catch (Exception ignored) {
            // không xảy ra
        }
        prefs(c).edit().putString(key, a.toString()).apply();
        if (sync) GitSync.changed(c);
    }

    /** Sửa danh sách đang hiện, giữ nguyên bia mộ đang có. */
    private static void save(Context c, String key, List<Item> visible) {
        List<Item> all = new ArrayList<>(visible);
        for (Item it : loadAll(c, key)) {
            if (!it.deleted) continue;
            boolean revived = false;
            for (Item v : visible) if (v.gid.equals(it.gid)) revived = true;
            if (!revived) all.add(it);
        }
        saveAll(c, key, all, true);
    }

    /** Xoá = đánh dấu bia mộ (để máy đồng bộ kia xoá theo). */
    private static void remove(Context c, String key, long id) {
        List<Item> all = loadAll(c, key);
        for (Item it : all) {
            if (it.id == id && !it.deleted) {
                it.deleted = true;
                it.updated = System.currentTimeMillis();
            }
        }
        saveAll(c, key, all, true);
    }

    // ---------------------------------------------------------------- ghi chú (mới nhất trên cùng)

    static List<Item> notes(Context c) {
        return load(c, NOTES);
    }

    static void addNote(Context c, String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        List<Item> l = load(c, NOTES);
        long now = System.currentTimeMillis();
        l.add(0, new Item(now, now, text));
        save(c, NOTES, l);
        if (l.size() > 200) remove(c, NOTES, l.get(l.size() - 1).id);   // quá 200: bỏ ghi chú cũ nhất
    }

    static void deleteNote(Context c, long id) {
        remove(c, NOTES, id);
    }

    // ---------------------------------------------------------------- bộ nhớ tạm

    static List<Item> clips(Context c) {
        return load(c, CLIPS);
    }

    /** Thêm chữ vừa sao chép (trùng thì đưa lên đầu). Nội dung nhạy cảm đã bị lọc từ ClipReadActivity. */
    static void addClip(Context c, String text) {
        if (text == null || text.trim().isEmpty() || looksSecret(text)) return;
        if (text.length() > 4000) text = text.substring(0, 4000);
        List<Item> all = loadAll(c, CLIPS);
        long now = System.currentTimeMillis();
        for (Item it : all) {                       // trùng: bỏ mục cũ (bia mộ), thêm lại lên đầu
            if (!it.deleted && it.text.equals(text)) {
                it.deleted = true;
                it.updated = now;
            }
        }
        all.add(0, new Item(now, now, text));
        int alive = 0;
        for (Item it : all) {                       // quá 30 mục: mục cũ nhất thành bia mộ
            if (it.deleted) continue;
            if (++alive > MAX_CLIPS) {
                it.deleted = true;
                it.updated = now;
            }
        }
        saveAll(c, CLIPS, all, GitSync.clipsOn(c));
    }

    static void deleteClip(Context c, long id) {
        remove(c, CLIPS, id);
    }

    static void clearClips(Context c) {
        List<Item> all = loadAll(c, CLIPS);
        long now = System.currentTimeMillis();
        for (Item it : all) {
            if (!it.deleted) {
                it.deleted = true;
                it.updated = now;
            }
        }
        saveAll(c, CLIPS, all, true);
    }

    /** Mã OTP 4–8 số đứng một mình: không lưu vào lịch sử. */
    private static boolean looksSecret(String s) {
        return s.trim().matches("\\d{4,8}");
    }

    // ---------------------------------------------------------------- nhắc nhở (sớm nhất trên cùng)

    static List<Item> reminders(Context c) {
        List<Item> l = load(c, REMINDERS);
        l.sort((a, b) -> Long.compare(a.time, b.time));
        return l;
    }

    /** "Họp 15:00", "mai 9h gọi mẹ", "30 phút nữa uống nước", "25.12 8:30 sinh nhật"… → null nếu không đọc được giờ. */
    static Item addReminder(Context c, String input) {
        Parsed p = parseWhen(input, System.currentTimeMillis());
        if (p == null) return null;
        long id = System.currentTimeMillis();
        Item it = new Item(id, p.at, p.title.isEmpty() ? "Nhắc nhở" : p.title);
        List<Item> l = load(c, REMINDERS);
        l.add(it);
        save(c, REMINDERS, l);
        schedule(c, it);
        return it;
    }

    static void deleteReminder(Context c, long id) {
        remove(c, REMINDERS, id);
        cancel(c, id);
    }

    static void cancel(Context c, long id) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(pending(c, id, ""));
    }

    /**
     * Sau khi máy khởi động lại / app cập nhật / đồng bộ xong: đặt lại báo thức cho nhắc nhở sắp tới, huỷ báo thức
     * của mục đã xoá; nhắc nhở đã qua quá 1 ngày thành bia mộ (không xoá hẳn: máy kia cũng xoá theo).
     */
    static void rescheduleAll(Context c) {
        long now = System.currentTimeMillis();
        List<Item> all = loadAll(c, REMINDERS);
        boolean changed = false;
        for (Item it : all) {
            if (!it.deleted && it.time < now - 86_400_000L) {
                it.deleted = true;
                it.updated = now;
                changed = true;
            }
            if (it.deleted) cancel(c, it.id);
            else if (it.time > now) schedule(c, it);
        }
        if (changed) saveAll(c, REMINDERS, all, true);
    }

    private static void schedule(Context c, Item it) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = pending(c, it.id, it.text);
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it.time, pi);
            } else {
                am.setWindow(AlarmManager.RTC_WAKEUP, it.time, 60_000, pi);   // chưa có quyền báo thức chính xác: lệch ≤ 1 phút
            }
        } catch (SecurityException ex) {
            am.setWindow(AlarmManager.RTC_WAKEUP, it.time, 60_000, pi);
        }
    }

    private static PendingIntent pending(Context c, long id, String text) {
        Intent i = new Intent(c, ReminderReceiver.class).putExtra("id", id).putExtra("text", text);
        return PendingIntent.getBroadcast(c, (int) id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // ---------------------------------------------------------------- đọc giờ (ParseWhen của Atoll, thêm tiếng Việt)

    static final class Parsed {
        final long at;
        final String title;

        Parsed(long at, String title) {
            this.at = at;
            this.title = title;
        }
    }

    private static final String UNITS = "(phút|phut|p|min|mins|minutes|giờ|gio|h|tiếng|tieng|hours?)";
    // "sau 30 phút" / "in 2h" / "30 phút nữa" — bắt buộc có sau/in/nữa để "9h" không bị hiểu là 9 tiếng
    private static final Pattern IN = Pattern.compile(
            "(?:(?:^|\\s)(?:sau|in)\\s+(\\d+)\\s*" + UNITS + "|(?:^|\\s)(\\d+)\\s*" + UNITS + "\\s*(?:nữa|nua|sau))(?=\\s|$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TIME = Pattern.compile("(?<![\\d.:])(\\d{1,2})(?:[:h](\\d{2})?|\\s*giờ(?:\\s*(\\d{1,2}))?)(?![\\d])",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE = Pattern.compile("(?<![\\d:])(\\d{1,2})[./](\\d{1,2})(?:[./](\\d{2,4}))?(?![\\d:])");
    private static final Pattern TOMORROW = Pattern.compile("(?:^|\\s)(mai|ngày mai|ngay mai|tomorrow)(?=\\s|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PM = Pattern.compile("(?:^|\\s)(chiều|chieu|tối|toi|pm)(?=\\s|$)", Pattern.CASE_INSENSITIVE);

    static Parsed parseWhen(String s, long now) {
        if (s == null) return null;
        String rest = " " + s.trim() + " ";
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        Matcher m = IN.matcher(rest);
        if (m.find()) {
            boolean pre = m.group(1) != null;
            int n = Integer.parseInt(pre ? m.group(1) : m.group(3));
            String u = (pre ? m.group(2) : m.group(4)).toLowerCase(Locale.ROOT);
            boolean hours = u.startsWith("g") || u.startsWith("h") || u.startsWith("t");
            String title = clean(rest.substring(0, m.start()) + " " + rest.substring(m.end()));
            return new Parsed(now + n * (hours ? 3_600_000L : 60_000L), title);
        }
        boolean hasDate = false, hasTime = false;
        Matcher d = DATE.matcher(rest);
        if (d.find()) {
            int day = Integer.parseInt(d.group(1)), mon = Integer.parseInt(d.group(2));
            if (day >= 1 && day <= 31 && mon >= 1 && mon <= 12) {
                cal.set(Calendar.MONTH, mon - 1);
                cal.set(Calendar.DAY_OF_MONTH, day);
                if (d.group(3) != null) {
                    int y = Integer.parseInt(d.group(3));
                    cal.set(Calendar.YEAR, y < 100 ? 2000 + y : y);
                } else if (cal.getTimeInMillis() < now - 86_400_000L) {
                    cal.add(Calendar.YEAR, 1);
                }
                hasDate = true;
                rest = rest.substring(0, d.start()) + " " + rest.substring(d.end());
            }
        }
        Matcher tm = TOMORROW.matcher(rest);
        boolean tomorrow = tm.find();
        if (tomorrow) {
            rest = rest.substring(0, tm.start()) + " " + rest.substring(tm.end());
            cal.add(Calendar.DAY_OF_MONTH, 1);
            hasDate = true;
        }
        Matcher pmM = PM.matcher(rest);
        boolean pm = pmM.find();
        if (pm) rest = rest.substring(0, pmM.start()) + " " + rest.substring(pmM.end());
        Matcher t = TIME.matcher(rest);
        if (t.find()) {
            int h = Integer.parseInt(t.group(1));
            String mm = t.group(2) != null ? t.group(2) : t.group(3);
            int min = mm != null ? Integer.parseInt(mm) : 0;
            if (h <= 23 && min <= 59) {
                if (pm && h < 12) h += 12;
                cal.set(Calendar.HOUR_OF_DAY, h);
                cal.set(Calendar.MINUTE, min);
                hasTime = true;
                rest = rest.substring(0, t.start()) + " " + rest.substring(t.end());
            }
        }
        if (!hasTime && !hasDate) return null;
        if (!hasTime) {
            cal.set(Calendar.HOUR_OF_DAY, 9);    // chỉ có ngày: 9 giờ sáng
            cal.set(Calendar.MINUTE, 0);
        }
        // giờ đã qua hôm nay (và không ghi ngày) → ngày mai
        if (!hasDate && cal.getTimeInMillis() <= now) cal.add(Calendar.DAY_OF_MONTH, 1);
        if (cal.getTimeInMillis() <= now) return null;
        return new Parsed(cal.getTimeInMillis(), clean(rest));
    }

    private static String clean(String s) {
        s = s.replaceAll("(?i)(^|\\s)(lúc|luc|vào|vao|at|on|nhắc|nhac|tôi|toi)(?=\\s|$)", " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() > 0) s = Character.toUpperCase(s.charAt(0)) + s.substring(1);
        return s;
    }

    /** "15:00 hôm nay", "9:00 mai", "08:30 25/12". */
    static String whenLabel(long at) {
        Calendar now = Calendar.getInstance(), c = Calendar.getInstance();
        c.setTimeInMillis(at);
        String hm = String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        int dd = c.get(Calendar.DAY_OF_YEAR) - now.get(Calendar.DAY_OF_YEAR)
                + (c.get(Calendar.YEAR) - now.get(Calendar.YEAR)) * 365;
        if (dd == 0) return hm + " hôm nay";
        if (dd == 1) return hm + " mai";
        return hm + " " + String.format(Locale.US, "%d/%d", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1);
    }

    /** "còn 12 phút", "còn 2 giờ", "đã qua". */
    static String inLabel(long at) {
        long d = at - System.currentTimeMillis();
        if (d <= 0) return "đã tới giờ";
        long min = (d + 59_999) / 60_000;
        if (min < 60) return "còn " + min + " phút";
        long h = min / 60;
        if (h < 24) return "còn " + h + " giờ" + (min % 60 > 0 ? " " + min % 60 + "p" : "");
        return "còn " + (h / 24) + " ngày";
    }
}
