package vn.islanddrop;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Thời tiết từ Open-Meteo (miễn phí, không cần khoá) — chuyển từ Atoll (Services/WeatherService.cs).
 * Chỉ gửi TÊN THÀNH PHỐ người dùng gõ (để lấy toạ độ) rồi toạ độ đó; KHÔNG dùng định vị máy.
 * Làm mới mỗi 15 phút khi bảng mở; lưu bản gần nhất để mở lên là có ngay.
 */
final class Weather {

    private Weather() {}

    static final class Data {
        String place = "";
        long fetchedAt;
        float temp, feels, wind, pressure, uv, precip;
        int humidity, code, windDir;
        boolean day = true;
        // 12 giờ tới
        final int[] hHour = new int[12], hCode = new int[12], hProb = new int[12];
        final float[] hTemp = new float[12];
        final boolean[] hDay = new boolean[12];
        // 7 ngày
        final String[] dName = new String[7];
        final int[] dCode = new int[7], dProb = new int[7];
        final float[] dMax = new float[7], dMin = new float[7];
        String sunrise = "", sunset = "";
    }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> new Thread(r, "weather"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Data data;
    private static boolean loading;
    static String error;

    static String city(Context c) {
        return prefs(c).getString("weather_city", "");
    }

    static void setCity(Context c, String city) {
        prefs(c).edit().putString("weather_city", city.trim()).remove("weather_json").apply();
        data = null;
        error = null;
    }

    static Data get(Context c) {
        if (data == null) {
            String js = prefs(c).getString("weather_json", null);
            if (js != null) {
                try {
                    data = parse(new JSONObject(js), prefs(c).getString("weather_place", ""));
                    data.fetchedAt = prefs(c).getLong("weather_at", 0);
                } catch (Exception ignored) {
                    data = null;
                }
            }
        }
        return data;
    }

    static boolean loading() {
        return loading;
    }

    /** Làm mới nếu cũ hơn 15 phút (hoặc force); done chạy trên luồng chính. */
    static void refresh(Context ctx, boolean force, Runnable done) {
        Context c = ctx.getApplicationContext();
        String city = city(c);
        Data d = get(c);
        if (city.isEmpty() || loading) return;
        if (!force && d != null && System.currentTimeMillis() - d.fetchedAt < 15 * 60_000) return;
        loading = true;
        error = null;
        String lang = Locale.getDefault().getLanguage();
        IO.execute(() -> {
            String err = null;
            try {
                JSONObject g = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name="
                        + URLEncoder.encode(city, "UTF-8") + "&count=1&language=" + lang + "&format=json"));
                JSONArray res = g.optJSONArray("results");
                if (res == null || res.length() == 0) {
                    err = "Không tìm thấy \"" + city + "\"";
                } else {
                    JSONObject p = res.getJSONObject(0);
                    double lat = p.getDouble("latitude"), lon = p.getDouble("longitude");
                    String place = p.optString("name", city);
                    String body = get(String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                            + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,surface_pressure,"
                            + "wind_speed_10m,wind_direction_10m,uv_index,precipitation"
                            + "&hourly=temperature_2m,weather_code,is_day,precipitation_probability"
                            + "&daily=weather_code,sunrise,sunset,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                            + "&timezone=auto&forecast_days=7&wind_speed_unit=ms", lat, lon));
                    Data nd = parse(new JSONObject(body), place);
                    nd.fetchedAt = System.currentTimeMillis();
                    prefs(c).edit().putString("weather_json", body).putString("weather_place", place)
                            .putLong("weather_at", nd.fetchedAt).apply();
                    MAIN.post(() -> data = nd);
                }
            } catch (Exception e) {
                err = "Không tải được thời tiết (kiểm tra mạng)";
            }
            final String fe = err;
            MAIN.post(() -> {
                loading = false;
                error = fe;
                if (done != null) done.run();
            });
        });
    }

    private static Data parse(JSONObject o, String place) throws Exception {
        Data d = new Data();
        d.place = place;
        JSONObject cur = o.getJSONObject("current");
        d.temp = (float) cur.optDouble("temperature_2m");
        d.feels = (float) cur.optDouble("apparent_temperature");
        d.humidity = cur.optInt("relative_humidity_2m");
        d.code = cur.optInt("weather_code");
        d.day = cur.optInt("is_day", 1) == 1;
        d.pressure = (float) cur.optDouble("surface_pressure");
        d.wind = (float) cur.optDouble("wind_speed_10m");
        d.windDir = cur.optInt("wind_direction_10m");
        d.uv = (float) cur.optDouble("uv_index", 0);
        d.precip = (float) cur.optDouble("precipitation", 0);
        String now = cur.optString("time");   // giờ địa phương "yyyy-MM-ddTHH:mm"
        JSONObject h = o.getJSONObject("hourly");
        JSONArray ht = h.getJSONArray("time");
        int start = 0;
        String hourNow = now.length() >= 13 ? now.substring(0, 13) : now;
        for (int i = 0; i < ht.length(); i++) {
            if (ht.getString(i).startsWith(hourNow)) {
                start = i;
                break;
            }
        }
        for (int i = 0; i < 12 && start + i < ht.length(); i++) {
            int k = start + i;
            String ts = ht.getString(k);
            d.hHour[i] = Integer.parseInt(ts.substring(11, 13));
            d.hTemp[i] = (float) h.getJSONArray("temperature_2m").optDouble(k);
            d.hCode[i] = h.getJSONArray("weather_code").optInt(k);
            d.hDay[i] = h.getJSONArray("is_day").optInt(k, 1) == 1;
            d.hProb[i] = h.getJSONArray("precipitation_probability").optInt(k);
        }
        JSONObject dd = o.getJSONObject("daily");
        JSONArray dt = dd.getJSONArray("time");
        String[] names = {"CN", "T2", "T3", "T4", "T5", "T6", "T7"};
        for (int i = 0; i < 7 && i < dt.length(); i++) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            String[] p = dt.getString(i).split("-");
            cal.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]));
            d.dName[i] = i == 0 ? "Nay" : names[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1];
            d.dCode[i] = dd.getJSONArray("weather_code").optInt(i);
            d.dMax[i] = (float) dd.getJSONArray("temperature_2m_max").optDouble(i);
            d.dMin[i] = (float) dd.getJSONArray("temperature_2m_min").optDouble(i);
            d.dProb[i] = dd.getJSONArray("precipitation_probability_max").optInt(i);
        }
        String sr = dd.getJSONArray("sunrise").optString(0), ss = dd.getJSONArray("sunset").optString(0);
        d.sunrise = sr.length() >= 16 ? sr.substring(11, 16) : "";
        d.sunset = ss.length() >= 16 ? ss.substring(11, 16) : "";
        return d;
    }

    /** Mã thời tiết WMO → biểu tượng. */
    static String glyph(int code, boolean day) {
        if (code == 0) return day ? "☀️" : "🌙";
        if (code <= 2) return day ? "🌤️" : "☁️";
        if (code == 3) return "☁️";
        if (code == 45 || code == 48) return "🌫️";
        if (code >= 51 && code <= 57) return "🌦️";
        if (code >= 61 && code <= 67) return "🌧️";
        if (code >= 71 && code <= 77) return "❄️";
        if (code >= 80 && code <= 82) return "🌧️";
        if (code >= 85 && code <= 86) return "🌨️";
        if (code >= 95) return "⛈️";
        return "🌡️";
    }

    static String describe(int code) {
        if (code == 0) return "Trời quang";
        if (code == 1) return "Ít mây";
        if (code == 2) return "Mây rải rác";
        if (code == 3) return "Nhiều mây";
        if (code == 45 || code == 48) return "Sương mù";
        if (code >= 51 && code <= 57) return "Mưa phùn";
        if (code >= 61 && code <= 65) return "Mưa";
        if (code == 66 || code == 67) return "Mưa lạnh";
        if (code >= 71 && code <= 77) return "Tuyết";
        if (code >= 80 && code <= 82) return "Mưa rào";
        if (code >= 85 && code <= 86) return "Mưa tuyết";
        if (code >= 95) return "Dông";
        return "—";
    }

    static String windName(int deg) {
        String[] n = {"Bắc", "Đông Bắc", "Đông", "Đông Nam", "Nam", "Tây Nam", "Tây", "Tây Bắc"};
        return n[((deg + 22) / 45) % 8];
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "IslandDrop");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
