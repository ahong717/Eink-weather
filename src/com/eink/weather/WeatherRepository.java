package com.eink.weather;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

public class WeatherRepository {
    private static final String PREFS = "eink_weather_prefs";
    private static final String KEY_CONFIG = "config_json_v2";
    private static final String KEY_CACHE = "weather_cache_json";
    public static final long MIN_REFRESH_COOLDOWN_MS = 45 * 60000L;
    private static final String UA_DEFAULT = "EinkWeather/2.0 (Android E-Ink; https://github.com/eink-weather)";

    public static class FetchResult {
        public final boolean ok;
        public final JSONObject data;
        public final String error;
        public FetchResult(boolean ok, JSONObject data, String error) {
            this.ok = ok;
            this.data = data;
            this.error = error;
        }
    }

    public static synchronized JSONObject getConfig(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_CONFIG, null);
        if (raw != null) {
            try {
                JSONObject cfg = new JSONObject(raw);
                if (!cfg.has("metricItems")) {
                    cfg.put("metricItems", buildDefaultMetricItems());
                } else {
                    JSONArray existing = cfg.getJSONArray("metricItems");
                    JSONArray filtered = new JSONArray();
                    boolean sunWasEnabled = false;
                    boolean sawOldSun = false;
                    for (int j = 0; j < existing.length(); j++) {
                        JSONObject item = existing.getJSONObject(j);
                        String mid = item.optString("id");
                        if ("sunrise".equals(mid) || "sunset".equals(mid)) {
                            sawOldSun = true;
                            if (item.optBoolean("enabled", true)) sunWasEnabled = true;
                            continue;
                        }
                        if (!"pressure".equals(mid) && !"visibility".equals(mid) && !"daylight".equals(mid)) {
                            filtered.put(item);
                        }
                    }
                    JSONArray defs = buildDefaultMetricItems();
                    for (int i = 0; i < defs.length(); i++) {
                        JSONObject d = defs.getJSONObject(i);
                        String id = d.getString("id");
                        boolean found = false;
                        for (int j = 0; j < filtered.length(); j++) {
                            if (id.equals(filtered.getJSONObject(j).optString("id"))) {
                                found = true;
                                break;
                            }
                        }
                        if (!found) {
                            if ("sun".equals(id) && sawOldSun) {
                                d.put("enabled", sunWasEnabled);
                            }
                            filtered.put(d);
                        }
                    }
                    cfg.put("metricItems", filtered);
                }
                if (!cfg.has("darkMode")) {
                    cfg.put("darkMode", false);
                }
                if (!cfg.has("dailyDays")) {
                    cfg.put("dailyDays", 7);
                }
                if (!cfg.has("lang")) {
                    cfg.put("lang", "sys");
                }
                if (!cfg.has("lockscreenPath")) {
                    cfg.put("lockscreenPath", "");
                }
                if (cfg.has("einkScreenOffOverlay")) {
                    cfg.remove("einkScreenOffOverlay");
                }
                if (!cfg.has("infoLinks")) {
                    cfg.put("infoLinks", buildDefaultInfoLinks());
                    cfg.put("infoLinksSeededV2", true);
                } else if (!cfg.optBoolean("infoLinksSeededV2", false)) {
                    JSONArray curLinks = cfg.getJSONArray("infoLinks");
                    JSONArray defLinks = buildDefaultInfoLinks();
                    for (int i = 0; i < defLinks.length(); i++) {
                        JSONObject dl = defLinks.getJSONObject(i);
                        String dUrl = dl.optString("url");
                        boolean exists = false;
                        for (int j = 0; j < curLinks.length(); j++) {
                            if (dUrl.equals(curLinks.getJSONObject(j).optString("url"))) {
                                exists = true;
                                break;
                            }
                        }
                        if (!exists) curLinks.put(dl);
                    }
                    cfg.put("infoLinksSeededV2", true);
                }
                return cfg;
            } catch (Exception ignored) {}
        }
        JSONObject def = buildDefaultConfig(ctx);
        sp.edit().putString(KEY_CONFIG, def.toString()).apply();
        return def;
    }

    public static synchronized void saveConfig(Context ctx, JSONObject cfg) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
           .edit().putString(KEY_CONFIG, cfg.toString()).apply();
    }

    public static synchronized JSONObject getAllCache(Context ctx) {
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CACHE, null);
        if (raw != null) {
            try { return new JSONObject(raw); } catch (Exception ignored) {}
        }
        return new JSONObject();
    }

    public static synchronized JSONObject getCachedWeather(Context ctx, String cacheKey) {
        return getAllCache(ctx).optJSONObject(cacheKey);
    }

    public static synchronized void putCachedWeather(Context ctx, String cacheKey, JSONObject data) {
        JSONObject all = getAllCache(ctx);
        try {
            all.put(cacheKey, data);
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
               .edit().putString(KEY_CACHE, all.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized void clearCache(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
           .edit().remove(KEY_CACHE).apply();
    }

    public static String getActiveCacheKey(JSONObject cfg) {
        String src = cfg.optString("source", "openmeteo");
        String cid = cfg.optString("activeCityId", "tp_daan");
        return src + ":" + cid;
    }

    public static JSONObject getActiveCity(JSONObject cfg) {
        JSONArray cities = cfg.optJSONArray("cities");
        String activeId = cfg.optString("activeCityId", "");
        if (cities != null) {
            for (int i = 0; i < cities.length(); i++) {
                JSONObject c = cities.optJSONObject(i);
                if (c != null && activeId.equals(c.optString("id"))) return c;
            }
            if (cities.length() > 0) return cities.optJSONObject(0);
        }
        JSONObject fallback = new JSONObject();
        try {
            fallback.put("id", "tp_daan");
            fallback.put("name", "台北市 大安區");
            fallback.put("cwaCounty", "臺北市");
            fallback.put("cwaDistrict", "大安區");
            fallback.put("lat", 25.0264);
            fallback.put("lon", 121.5436);
        } catch (Exception ignored) {}
        return fallback;
    }

    private static JSONObject buildDefaultConfig(Context ctx) {
        JSONObject cfg = new JSONObject();
        try {
            cfg.put("source", "openmeteo");
            String fileKey = readCwaKeyFile(ctx);
            cfg.put("cwaKey", fileKey);
            cfg.put("refreshHours", 1.5);
            cfg.put("mode", "standby"); // "standby" | "signage"
            cfg.put("autoLockscreen", false);
            cfg.put("autoLocateOnLaunch", true);
            cfg.put("darkMode", false);
            cfg.put("dailyDays", 7);
            cfg.put("lang", "sys");
            cfg.put("lockscreenPath", "");
            cfg.put("activeCityId", "tp_daan");

            JSONArray cities = new JSONArray();
            cities.put(makeCity("tp_daan", "台北市 大安區", "臺北市", "大安區", 25.0264, 121.5436));
            cities.put(makeCity("ntp_sanchong", "新北市 三重區", "新北市", "三重區", 25.0615, 121.4881));
            cities.put(makeCity("tc_xitun", "台中市 西屯區", "臺中市", "西屯區", 24.1628, 120.6416));
            cities.put(makeCity("kh_zuoying", "高雄市 左營區", "高雄市", "左營區", 22.6889, 120.2947));
            cfg.put("cities", cities);

            JSONArray sections = new JSONArray();
            sections.put(makeSec("alert", "警報橫幅（有警報才顯示）", true));
            sections.put(makeSec("hourly", "逐時預報", true));
            sections.put(makeSec("daily", "未來預報", true));
            sections.put(makeSec("metrics", "精簡指標方格", true));
            cfg.put("sections", sections);
            cfg.put("metricItems", buildDefaultMetricItems());
            cfg.put("infoLinks", buildDefaultInfoLinks());
            cfg.put("infoLinksSeededV2", true);
        } catch (Exception ignored) {}
        return cfg;
    }

    private static JSONArray buildDefaultInfoLinks() throws Exception {
        JSONArray links = new JSONArray();
        links.put(makeLink("潮汐預報（中央氣象署）", "https://www.cwa.gov.tw/V8/C/M/tide.html"));
        links.put(makeLink("民生示警公開平台", "https://alerts.ncdr.nat.gov.tw/web/alerts/immediate"));
        links.put(makeLink("中央氣象署 地震報告", "https://www.cwa.gov.tw/V8/C/E/index.html"));
        return links;
    }

    private static JSONObject makeLink(String title, String url) throws Exception {
        JSONObject o = new JSONObject();
        o.put("title", title);
        o.put("url", url);
        return o;
    }

    private static JSONArray buildDefaultMetricItems() throws Exception {
        JSONArray items = new JSONArray();
        items.put(makeSec("humidity", "濕度 / 露點", true));
        items.put(makeSec("wind", "風向 / 風速", true));
        items.put(makeSec("rainToday", "今日雨量 (mm)", true));
        items.put(makeSec("aqi", "空氣品質 (AQI)", true));
        items.put(makeSec("uv", "紫外線 (UV)", true));
        items.put(makeSec("sun", "日出 / 日沒", true));
        return items;
    }

    private static JSONObject makeCity(String id, String name, String county, String dist, double lat, double lon) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("cwaCounty", county);
        o.put("cwaDistrict", dist);
        o.put("lat", lat);
        o.put("lon", lon);
        return o;
    }

    private static JSONObject makeSec(String id, String name, boolean enabled) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("enabled", enabled);
        return o;
    }

    public static String readCwaKeyFile(Context ctx) {
        try {
            File dir = ctx.getExternalFilesDir(null);
            if (dir == null) return "";
            File f = new File(dir, "cwa_api_key.txt");
            if (!f.exists() || !f.isFile()) return "";
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    br.close();
                    return trimmed;
                }
            }
            br.close();
        } catch (Exception ignored) {}
        return "";
    }

    public static String getCwaKeyFilePath(Context ctx) {
        File dir = ctx.getExternalFilesDir(null);
        return dir != null ? new File(dir, "cwa_api_key.txt").getAbsolutePath() : "";
    }

    public static JSONObject loadTownshipsJson(Context ctx) {
        try {
            InputStream is = ctx.getAssets().open("tw_townships.json");
            BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return new JSONObject(sb.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static boolean isCacheStale(Context ctx, boolean halfThreshold) {
        JSONObject cfg = getConfig(ctx);
        double hrs = cfg.optDouble("refreshHours", 1.5);
        if (hrs <= 0) return false;
        String ck = getActiveCacheKey(cfg);
        JSONObject cached = getCachedWeather(ctx, ck);
        if (cached == null) return true;
        long lastSuccess = cached.optLong("lastSuccessAt", 0);
        if (lastSuccess <= 0) return true;
        long intervalMs = (long) (hrs * 3600000.0);
        long thresholdMs = halfThreshold
            ? Math.max(MIN_REFRESH_COOLDOWN_MS, intervalMs / 2L)
            : Math.max(MIN_REFRESH_COOLDOWN_MS, intervalMs);
        return (System.currentTimeMillis() - lastSuccess) >= thresholdMs;
    }

    public static int getRemainingCooldownMinutes(Context ctx) {
        JSONObject cfg = getConfig(ctx);
        String ck = getActiveCacheKey(cfg);
        JSONObject cached = getCachedWeather(ctx, ck);
        if (cached == null) return 0;
        long lastSuccess = cached.optLong("lastSuccessAt", 0);
        if (lastSuccess <= 0) return 0;
        long elapsed = System.currentTimeMillis() - lastSuccess;
        if (elapsed >= MIN_REFRESH_COOLDOWN_MS) return 0;
        return Math.max(1, (int) Math.ceil((MIN_REFRESH_COOLDOWN_MS - elapsed) / 60000.0));
    }

    public static FetchResult fetchAndCache(Context ctx) {
        JSONObject cfg = getConfig(ctx);
        JSONObject city = getActiveCity(cfg);
        String source = cfg.optString("source", "openmeteo");
        String cacheKey = source + ":" + city.optString("id");
        try {
            JSONObject data;
            if ("cwa".equals(source)) {
                data = fetchCwa(ctx, cfg, city);
            } else if ("metno".equals(source)) {
                data = fetchMetNo(cfg, city);
            } else {
                data = fetchOpenMeteo(cfg, city);
            }
            long now = System.currentTimeMillis();
            data.put("updatedAt", now);
            data.put("lastSuccessAt", now);
            data.put("city", city);
            putCachedWeather(ctx, cacheKey, data);
            return new FetchResult(true, data, null);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return new FetchResult(false, getCachedWeather(ctx, cacheKey), msg);
        }
    }

    public static String httpGet(String urlStr, String userAgent) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", userAgent != null ? userAgent : UA_DEFAULT);
            conn.setRequestProperty("Accept", "application/json");
            int status = conn.getResponseCode();
            InputStream is = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                char[] buf = new char[4096];
                int n;
                while ((n = br.read(buf)) != -1) sb.append(buf, 0, n);
                br.close();
            }
            if (status < 200 || status >= 300) {
                throw new Exception("HTTP " + status);
            }
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static JSONObject fetchAirQuality(double lat, double lon) {
        try {
            String url = String.format(Locale.US,
                "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.4f&longitude=%.4f&current=us_aqi,uv_index&timezone=auto",
                lat, lon);
            JSONObject current = new JSONObject(httpGet(url, UA_DEFAULT)).optJSONObject("current");
            if (current != null) current.put("_receivedAt", System.currentTimeMillis());
            return current;
        } catch (Exception e) {
            return null;
        }
    }

    private static JSONArray fetchAllAlerts(JSONObject cfg, JSONObject city) {
        JSONArray out = new JSONArray();
        String county = city.optString("cwaCounty", "");
        // 1. NCDR keyless alerts
        try {
            String raw = httpGet("https://alerts.ncdr.nat.gov.tw/JSONAtomFeed.ashx", UA_DEFAULT);
            JSONObject root = new JSONObject(raw);
            JSONArray entries = root.optJSONArray("entry");
            long now = System.currentTimeMillis();
            if (entries != null) {
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject e = entries.optJSONObject(i);
                    if (e == null) continue;
                    String expires = e.optString("expires", "");
                    long expMs = parseIsoTime(expires);
                    if (expMs > 0 && expMs < now) continue;
                    if (expMs <= 0) {
                        long updMs = parseIsoTime(e.optString("updated", ""));
                        if (updMs > 0 && (now - updMs) > 24L * 3600L * 1000L) continue;
                    }

                    JSONObject cat = e.optJSONObject("category");
                    String term = cat != null ? cat.optString("@term", "") : "";
                    String title = e.optString("title", "");
                    String summary = "";
                    Object sumObj = e.opt("summary");
                    if (sumObj instanceof JSONObject) summary = ((JSONObject) sumObj).optString("#text", "");
                    else if (sumObj != null) summary = String.valueOf(sumObj);

                    boolean isWeather = term.contains("氣象") || term.contains("颱風") || term.contains("豪雨")
                        || term.contains("低溫") || term.contains("強風") || term.contains("濃霧")
                        || title.contains("颱風") || title.contains("雨") || title.contains("風") || title.contains("低溫");
                    if (!isWeather) continue;

                    boolean matchesArea = county.isEmpty() || title.contains("颱風") || summary.contains(county)
                        || summary.contains(county.replace("臺", "台")) || summary.contains("臺灣") || summary.contains("台灣");
                    if (matchesArea) {
                        JSONObject a = new JSONObject();
                        String cleanTitle = title.isEmpty() ? term : title;
                        String cleanSum = summary.replaceAll("\\s+", " ").trim();
                        String eff = e.optString("effective", e.optString("updated", ""));
                        String exp = e.optString("expires", "");
                        String timeRange = "";
                        if (!eff.isEmpty() && eff.length() >= 16) timeRange = eff.substring(5, 16).replace("T", " ");
                        if (!exp.isEmpty() && exp.length() >= 16) {
                            String expShort = exp.substring(5, 16).replace("T", " ");
                            timeRange = timeRange.isEmpty() ? ("至 " + expShort) : (timeRange + " ~ " + expShort);
                        }
                        a.put("title", cleanTitle);
                        a.put("source", "NCDR 民生示警");
                        a.put("timeRange", timeRange);
                        a.put("desc", cleanSum.isEmpty() ? term : trimText(cleanSum, 60));
                        a.put("fullDesc", cleanSum.isEmpty() ? cleanTitle : cleanSum);
                        out.put(a);
                    }
                }
            }
        } catch (Exception ignored) {}

        // 2. CWA Alerts if CWA source or CWA Key present
        String key = cfg.optString("cwaKey", "").trim();
        if (!key.isEmpty()) {
            try {
                String encKey = URLEncoder.encode(key, "UTF-8");
                long now = System.currentTimeMillis();
                long maxAge = 24L * 3600L * 1000L;
                String[] dsIds = {"W-C0034-005", "W-C0034-001"};
                for (String dsId : dsIds) {
                    try {
                        String raw = httpGet("https://opendata.cwa.gov.tw/api/v1/rest/datastore/" + dsId + "?Authorization=" + encKey, UA_DEFAULT);
                        JSONObject rec = new JSONObject(raw).optJSONObject("records");
                        if (rec == null) continue;
                        JSONObject tc = rec.optJSONObject("tropicalCyclones");
                        if (tc == null) tc = rec.optJSONObject("TropicalCyclones");
                        if (tc == null) continue;
                        JSONArray list = tc.optJSONArray("tropicalCyclone");
                        if (list == null) list = tc.optJSONArray("TropicalCyclone");
                        if (list == null) continue;
                        for (int i = 0; i < list.length(); i++) {
                            JSONObject item = list.optJSONObject(i);
                            if (item == null) continue;
                            long latestMs = 0;
                            String latestStr = "";
                            JSONObject ad = item.optJSONObject("analysisData");
                            if (ad == null) ad = item.optJSONObject("AnalysisData");
                            JSONArray fixes = ad != null ? (ad.optJSONArray("fix") != null ? ad.optJSONArray("fix") : ad.optJSONArray("Fix")) : null;
                            if (fixes != null) {
                                for (int j = 0; j < fixes.length(); j++) {
                                    JSONObject f = fixes.optJSONObject(j);
                                    if (f == null) continue;
                                    String tStr = optAny(f, "fixTime", "FixTime", "DateTime", "dateTime");
                                    long ms = parseIsoTime(tStr);
                                    if (ms > latestMs) { latestMs = ms; latestStr = tStr; }
                                }
                            }
                            if (latestMs > 0 && (now - latestMs) <= maxAge) {
                                String name = optAny(item, "cwaTyphoonName", "CwaTyphoonName", "typhoonName", "TyphoonName");
                                if (name.isEmpty()) name = "颱風警報/消息";
                                String fixShort = latestStr.substring(0, Math.min(16, latestStr.length())).replace("T", " ");
                                JSONObject a = new JSONObject();
                                a.put("title", "颱風動態：" + name);
                                a.put("source", "中央氣象署");
                                a.put("timeRange", "定位 " + fixShort);
                                a.put("desc", "最新定位 " + fixShort);
                                a.put("fullDesc", "颱風名稱：" + name + "\n最新定位時間：" + fixShort + "\n請留意中央氣象署最新颱風動態與警報資訊。");
                                out.put(a);
                            }
                        }
                    } catch (Exception ignored) {}
                }
                try {
                    String raw = httpGet("https://opendata.cwa.gov.tw/api/v1/rest/datastore/W-C0033-001?Authorization=" + encKey, UA_DEFAULT);
                    JSONObject rec = new JSONObject(raw).optJSONObject("records");
                    JSONArray locs = rec != null ? rec.optJSONArray("location") : null;
                    if (locs != null) {
                        for (int i = 0; i < locs.length(); i++) {
                            JSONObject loc = locs.optJSONObject(i);
                            if (loc == null) continue;
                            String ln = loc.optString("locationName", "");
                            boolean match = county.isEmpty() || ln.contains(county) || county.contains(ln);
                            JSONObject hc = loc.optJSONObject("hazardConditions");
                            JSONArray haz = hc != null ? hc.optJSONArray("hazards") : null;
                            if (match && haz != null) {
                                for (int j = 0; j < haz.length(); j++) {
                                    JSONObject h = haz.optJSONObject(j);
                                    if (h == null) continue;
                                    String startT = "";
                                    String endT = "";
                                    JSONObject vt = h.optJSONObject("validTime");
                                    if (vt != null) {
                                        startT = vt.optString("startTime", "");
                                        endT = vt.optString("endTime", "");
                                        long endMs = parseIsoTime(endT);
                                        if (endMs > 0 && endMs < now) continue;
                                    }
                                    JSONObject info = h.optJSONObject("info");
                                    String phen = info != null ? info.optString("phenomena", "天氣警特報") : "天氣警特報";
                                    String sig = info != null ? info.optString("significance", "") : "";
                                    String tr = "";
                                    if (startT.length() >= 16) tr = startT.substring(5, 16).replace("T", " ");
                                    if (endT.length() >= 16) {
                                        String es = endT.substring(5, 16).replace("T", " ");
                                        tr = tr.isEmpty() ? ("至 " + es) : (tr + " ~ " + es);
                                    }
                                    JSONObject a = new JSONObject();
                                    a.put("title", ln + " " + phen + sig);
                                    a.put("source", "中央氣象署");
                                    a.put("timeRange", tr);
                                    a.put("desc", tr.isEmpty() ? (phen + sig + "生效中") : tr);
                                    a.put("fullDesc", ln + "發布" + phen + sig + (tr.isEmpty() ? "" : "\n有效時段：" + tr) + "\n請留意最新天氣變化並注意安全。");
                                    out.put(a);
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static JSONObject fetchOpenMeteo(JSONObject cfg, JSONObject city) throws Exception {
        double lat = city.optDouble("lat", 25.033);
        double lon = city.optDouble("lon", 121.5654);
        String url = String.format(Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,wind_direction_10m,dew_point_2m,surface_pressure,visibility" +
            "&hourly=temperature_2m,precipitation_probability,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max,precipitation_sum,sunrise,sunset" +
            "&wind_speed_unit=ms&timezone=auto&past_hours=6&forecast_days=7", lat, lon);
        JSONObject wx = new JSONObject(httpGet(url, UA_DEFAULT));
        long receivedAt = System.currentTimeMillis();
        JSONObject aqiCur = fetchAirQuality(lat, lon);
        JSONArray alerts = fetchAllAlerts(cfg, city);

        JSONObject cur = wx.optJSONObject("current");
        if (cur == null) cur = new JSONObject();
        int curCode = cur.optInt("weather_code", 2);
        String[] curInfo = wmoToInfo(curCode);

        JSONObject hourlyObj = wx.optJSONObject("hourly");
        JSONArray hTimes = hourlyObj != null ? hourlyObj.optJSONArray("time") : new JSONArray();
        JSONArray hTemps = hourlyObj != null ? hourlyObj.optJSONArray("temperature_2m") : new JSONArray();
        JSONArray hPops = hourlyObj != null ? hourlyObj.optJSONArray("precipitation_probability") : new JSONArray();
        JSONArray hCodes = hourlyObj != null ? hourlyObj.optJSONArray("weather_code") : new JSONArray();
        String forecastZone = wx.optString("timezone", ZoneId.systemDefault().getId());
        JSONArray rainPeriods = openMeteoRainPeriods(hTimes, hPops, forecastZone);

        String nowHourPrefix = cur.optString("time", "");
        if (nowHourPrefix.length() >= 13) nowHourPrefix = nowHourPrefix.substring(0, 13);
        int startIdx = 0;
        for (int i = 0; i < hTimes.length(); i++) {
            if (hTimes.optString(i, "").compareTo(nowHourPrefix) >= 0) {
                startIdx = i;
                break;
            }
        }

        JSONArray pastHourly = new JSONArray();
        for (int i = Math.max(0, startIdx - 6); i < startIdx; i++) {
            pastHourly.put(makeHourItem(
                hTimes.optString(i, "").length() >= 16 ? hTimes.optString(i).substring(11, 16) : "--:--",
                hTemps.isNull(i) ? "—" : String.valueOf(Math.round(hTemps.optDouble(i))),
                hPops.isNull(i) ? "—" : String.valueOf(Math.round(hPops.optDouble(i))),
                wmoToInfo(hCodes.optInt(i, 2))[1],
                false
            ));
        }

        JSONArray futureHourly = new JSONArray();
        for (int i = startIdx; i < Math.min(startIdx + 30, hTimes.length()); i++) {
            futureHourly.put(makeHourItem(
                hTimes.optString(i, "").length() >= 16 ? hTimes.optString(i).substring(11, 16) : "--:--",
                hTemps.isNull(i) ? "—" : String.valueOf(Math.round(hTemps.optDouble(i))),
                hPops.isNull(i) ? "—" : String.valueOf(Math.round(hPops.optDouble(i))),
                wmoToInfo(hCodes.optInt(i, 2))[1],
                i == startIdx
            ));
        }

        JSONObject dailyObj = wx.optJSONObject("daily");
        JSONArray dTimes = dailyObj != null ? dailyObj.optJSONArray("time") : new JSONArray();
        JSONArray dCodes = dailyObj != null ? dailyObj.optJSONArray("weather_code") : new JSONArray();
        JSONArray dMin = dailyObj != null ? dailyObj.optJSONArray("temperature_2m_min") : new JSONArray();
        JSONArray dMax = dailyObj != null ? dailyObj.optJSONArray("temperature_2m_max") : new JSONArray();
        JSONArray dPop = dailyObj != null ? dailyObj.optJSONArray("precipitation_probability_max") : new JSONArray();
        JSONArray dUv = dailyObj != null ? dailyObj.optJSONArray("uv_index_max") : new JSONArray();
        JSONArray dRain = dailyObj != null ? dailyObj.optJSONArray("precipitation_sum") : new JSONArray();
        JSONArray dRise = dailyObj != null ? dailyObj.optJSONArray("sunrise") : new JSONArray();
        JSONArray dSet = dailyObj != null ? dailyObj.optJSONArray("sunset") : new JSONArray();

        JSONArray daily = new JSONArray();
        for (int i = 0; i < dTimes.length(); i++) {
            JSONObject d = new JSONObject();
            d.put("date", dTimes.optString(i, ""));
            d.put("icon", wmoToInfo(dCodes.optInt(i, 2))[1]);
            d.put("min", (int) Math.round(dMin.optDouble(i, 20)));
            d.put("max", (int) Math.round(dMax.optDouble(i, 25)));
            d.put("pop", dPop.isNull(i) ? "—" : String.valueOf(Math.round(dPop.optDouble(i))));
            daily.put(d);
        }

        String curPop = futureHourly.length() > 0 ? futureHourly.optJSONObject(0).optString("pop", "—") : "—";
        String aqiVal = (aqiCur != null && !aqiCur.isNull("us_aqi")) ? String.valueOf(Math.round(aqiCur.optDouble("us_aqi"))) : "—";
        String uvVal = "—";
        if (aqiCur != null && !aqiCur.isNull("uv_index")) uvVal = String.format(Locale.US, "%.1f", aqiCur.optDouble("uv_index"));
        else if (dUv != null && dUv.length() > 0 && !dUv.isNull(0)) uvVal = String.format(Locale.US, "%.1f", dUv.optDouble(0));

        JSONObject current = new JSONObject();
        current.put("temp", cur.isNull("temperature_2m") ? "—" : String.valueOf(Math.round(cur.optDouble("temperature_2m"))));
        current.put("feels", cur.isNull("apparent_temperature") ? "—" : String.valueOf(Math.round(cur.optDouble("apparent_temperature"))));
        current.put("cond", curInfo[0]);
        current.put("icon", curInfo[1]);
        current.put("pop", curPop);
        current.put("humidity", cur.isNull("relative_humidity_2m") ? "—" : String.valueOf(Math.round(cur.optDouble("relative_humidity_2m"))));
        current.put("dewPoint", cur.isNull("dew_point_2m") ? "—" : String.valueOf(Math.round(cur.optDouble("dew_point_2m"))));
        current.put("windDir", cur.isNull("wind_direction_10m") ? "—" : degToDir(cur.optDouble("wind_direction_10m")));
        current.put("windSpeed", cur.isNull("wind_speed_10m") ? "—" : String.format(Locale.US, "%.1f", cur.optDouble("wind_speed_10m")));
        current.put("aqi", aqiVal);
        current.put("aqiLabel", aqiLabel(aqiVal));
        current.put("uv", uvVal);
        current.put("uvLabel", uvLabel(uvVal));
        current.put("pressure", cur.isNull("surface_pressure") ? "—" : String.valueOf(Math.round(cur.optDouble("surface_pressure"))));
        current.put("visibility", cur.isNull("visibility") ? "—" : String.valueOf(Math.round(cur.optDouble("visibility") / 1000.0)));
        current.put("rainToday", (dRain != null && dRain.length() > 0 && !dRain.isNull(0)) ? String.valueOf(Math.round(dRain.optDouble(0))) : "—");
        fillSunTimes(current,
            (dRise != null && dRise.length() > 0) ? dRise.optString(0, "") : "",
            (dSet != null && dSet.length() > 0) ? dSet.optString(0, "") : "");

        JSONObject out = new JSONObject();
        out.put("sourceKey", "openmeteo");
        out.put("sourceName", "Open-Meteo");
        out.put("attribution", "來源：Open-Meteo");
        out.put("hourlyIntervalHours", 1);
        out.put("current", current);
        out.put("pastHourly", pastHourly);
        out.put("futureHourly", futureHourly);
        out.put("forecastZone", forecastZone);
        out.put("rainPeriods", rainPeriods);
        out.put("daily", daily);
        out.put("alerts", alerts);
        JSONObject trace = new JSONObject();
        putTrace(trace, sourceTrace("Open-Meteo", "Forecast / current", "預報",
                receivedAt, cur.optString("time"), ""), "temp", "feels", "cond", "humidity", "dewPoint", "windDir", "windSpeed");
        putTrace(trace, sourceTrace("Open-Meteo", "Forecast / daily", "每日預報",
                receivedAt, "", ""), "daily", "highLow");
        putTrace(trace, sourceTrace("Open-Meteo", "Forecast / daily", "每日預報",
                receivedAt, dTimes.optString(0, ""), ""), "rainToday", "sunrise", "sunset");
        putTrace(trace, sourceTrace("Open-Meteo", "Forecast / hourly", "分時預報",
                receivedAt, "", ""), "hourly", "rain");
        addAirTrace(trace, aqiCur);
        if (aqiCur == null || aqiCur.isNull("uv_index")) {
            putTrace(trace, sourceTrace("Open-Meteo", "Forecast / daily UV max", "每日預報",
                    receivedAt, dTimes.optString(0, ""), ""), "uv");
        }
        out.put("provenance", trace);
        return out;
    }

    private static JSONObject fetchMetNo(JSONObject cfg, JSONObject city) throws Exception {
        double lat = city.optDouble("lat", 25.033);
        double lon = city.optDouble("lon", 121.5654);
        String url = String.format(Locale.US, "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.4f&lon=%.4f", lat, lon);
        JSONObject root = new JSONObject(httpGet(url, UA_DEFAULT));
        long receivedAt = System.currentTimeMillis();
        JSONObject aqiCur = fetchAirQuality(lat, lon);
        JSONArray alerts = fetchAllAlerts(cfg, city);

        JSONObject props = root.optJSONObject("properties");
        JSONArray ts = props != null ? props.optJSONArray("timeseries") : new JSONArray();
        if (ts == null || ts.length() == 0) throw new Exception("MET Norway 無資料");

        SimpleDateFormat localHm = new SimpleDateFormat("HH:mm", Locale.US);
        SimpleDateFormat localYmd = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        localHm.setTimeZone(TimeZone.getTimeZone("Asia/Taipei"));
        localYmd.setTimeZone(TimeZone.getTimeZone("Asia/Taipei"));

        long now = System.currentTimeMillis();
        int curIdx = 0;
        long bestDiff = Long.MAX_VALUE;
        for (int i = 0; i < ts.length(); i++) {
            long ms = parseIsoTime(ts.optJSONObject(i).optString("time", ""));
            long diff = Math.abs(ms - now);
            if (diff < bestDiff) { bestDiff = diff; curIdx = i; }
        }

        JSONObject curEntry = ts.optJSONObject(curIdx);
        JSONObject curData = curEntry.optJSONObject("data");
        JSONObject curInst = curData.optJSONObject("instant").optJSONObject("details");
        JSONObject curNext1 = curData.optJSONObject("next_1_hours");
        if (curNext1 == null) curNext1 = curData.optJSONObject("next_6_hours");
        String curSym = curNext1 != null && curNext1.optJSONObject("summary") != null
            ? curNext1.optJSONObject("summary").optString("symbol_code", "cloudy") : "cloudy";
        String[] curInfo = metSymbolToInfo(curSym);

        JSONArray pastHourly = new JSONArray();
        for (int i = Math.max(0, curIdx - 6); i < curIdx; i++) {
            pastHourly.put(parseMetHourItem(ts.optJSONObject(i), localHm, false));
        }
        JSONArray futureHourly = new JSONArray();
        for (int i = curIdx; i < Math.min(curIdx + 30, ts.length()); i++) {
            futureHourly.put(parseMetHourItem(ts.optJSONObject(i), localHm, i == curIdx));
        }

        Map<String, double[]> dayMinMax = new LinkedHashMap<>();
        Map<String, String> dayIcon = new LinkedHashMap<>();
        Map<String, Double> dayRainSum = new LinkedHashMap<>();
        for (int i = curIdx; i < ts.length(); i++) {
            JSONObject e = ts.optJSONObject(i);
            long ms = parseIsoTime(e.optString("time", ""));
            if (ms <= 0) continue;
            String ymd = localYmd.format(new Date(ms));
            double t = e.optJSONObject("data").optJSONObject("instant").optJSONObject("details").optDouble("air_temperature", 22);
            double[] mm = dayMinMax.get(ymd);
            if (mm == null) {
                dayMinMax.put(ymd, new double[]{t, t});
                JSONObject n6 = e.optJSONObject("data").optJSONObject("next_6_hours");
                if (n6 == null) n6 = e.optJSONObject("data").optJSONObject("next_1_hours");
                String sc = n6 != null && n6.optJSONObject("summary") != null ? n6.optJSONObject("summary").optString("symbol_code", "cloudy") : "cloudy";
                dayIcon.put(ymd, metSymbolToInfo(sc)[1]);
            } else {
                mm[0] = Math.min(mm[0], t);
                mm[1] = Math.max(mm[1], t);
            }
            JSONObject ed = e.optJSONObject("data");
            JSONObject n1 = ed != null ? ed.optJSONObject("next_1_hours") : null;
            JSONObject n6 = ed != null ? ed.optJSONObject("next_6_hours") : null;
            double rainStep = 0;
            if (n1 != null && n1.optJSONObject("details") != null && !n1.optJSONObject("details").isNull("precipitation_amount")) {
                rainStep = n1.optJSONObject("details").optDouble("precipitation_amount", 0);
            } else if (n6 != null && n6.optJSONObject("details") != null && !n6.optJSONObject("details").isNull("precipitation_amount")) {
                String hm = localHm.format(new Date(ms));
                int hr = 0;
                try { hr = Integer.parseInt(hm.substring(0, 2)); } catch (Exception ignored) {}
                if (hr % 6 == 0) rainStep = n6.optJSONObject("details").optDouble("precipitation_amount", 0);
            }
            dayRainSum.put(ymd, (dayRainSum.containsKey(ymd) ? dayRainSum.get(ymd) : 0.0) + rainStep);
        }
        JSONArray daily = new JSONArray();
        int dc = 0;
        String todayRainStr = "—";
        for (Map.Entry<String, double[]> en : dayMinMax.entrySet()) {
            if (dc >= 7) break;
            double rSum = dayRainSum.containsKey(en.getKey()) ? dayRainSum.get(en.getKey()) : 0.0;
            String rStr = rSum < 0.05 ? "0" : String.format(Locale.US, "%.1f", rSum);
            if (dc == 0) todayRainStr = rStr;
            dc++;
            JSONObject d = new JSONObject();
            d.put("date", en.getKey());
            d.put("icon", dayIcon.get(en.getKey()));
            d.put("min", (int) Math.round(en.getValue()[0]));
            d.put("max", (int) Math.round(en.getValue()[1]));
            d.put("pop", rStr);
            daily.put(d);
        }

        String aqiVal = (aqiCur != null && !aqiCur.isNull("us_aqi")) ? String.valueOf(Math.round(aqiCur.optDouble("us_aqi"))) : "—";
        String uvVal = (aqiCur != null && !aqiCur.isNull("uv_index")) ? String.format(Locale.US, "%.1f", aqiCur.optDouble("uv_index")) : "—";

        String curPop = "—";
        if (curNext1 != null && curNext1.optJSONObject("details") != null && !curNext1.optJSONObject("details").isNull("precipitation_amount")) {
            double amt = curNext1.optJSONObject("details").optDouble("precipitation_amount", 0);
            curPop = amt < 0.05 ? "0" : String.format(Locale.US, "%.1f", amt);
        }

        JSONObject current = new JSONObject();
        current.put("temp", curInst.isNull("air_temperature") ? "—" : String.valueOf(Math.round(curInst.optDouble("air_temperature"))));
        current.put("feels", "—");
        current.put("cond", curInfo[0]);
        current.put("icon", curInfo[1]);
        current.put("pop", curPop);
        current.put("humidity", curInst.isNull("relative_humidity") ? "—" : String.valueOf(Math.round(curInst.optDouble("relative_humidity"))));
        current.put("dewPoint", curInst.isNull("dew_point_temperature") ? "—" : String.valueOf(Math.round(curInst.optDouble("dew_point_temperature"))));
        current.put("windDir", curInst.isNull("wind_from_direction") ? "—" : degToDir(curInst.optDouble("wind_from_direction")));
        current.put("windSpeed", curInst.isNull("wind_speed") ? "—" : String.format(Locale.US, "%.1f", curInst.optDouble("wind_speed")));
        current.put("aqi", aqiVal);
        current.put("aqiLabel", aqiLabel(aqiVal));
        current.put("uv", uvVal);
        current.put("uvLabel", uvLabel(uvVal));
        current.put("pressure", curInst.isNull("air_pressure_at_sea_level") ? "—" : String.valueOf(Math.round(curInst.optDouble("air_pressure_at_sea_level"))));
        JSONObject omExtras = fetchOpenMeteoCurrentExtras(lat, lon);
        if ("—".equals(current.optString("pressure", "—")) && omExtras.has("pressure")) {
            current.put("pressure", omExtras.optString("pressure", "—"));
        }
        current.put("visibility", omExtras.optString("visibility", "—"));
        current.put("rainToday", !"—".equals(todayRainStr) ? todayRainStr : omExtras.optString("rainToday", "—"));
        calcSunTimes(lat, lon, current);

        JSONObject out = new JSONObject();
        out.put("sourceKey", "metno");
        out.put("sourceName", "MET Norway");
        out.put("attribution", "來源：MET Norway");
        out.put("popUnit", "mm");
        out.put("forecastZone", "Asia/Taipei");
        out.put("hourlyIntervalHours", 1);
        out.put("current", current);
        out.put("pastHourly", pastHourly);
        out.put("futureHourly", futureHourly);
        out.put("daily", daily);
        out.put("alerts", alerts);
        JSONObject trace = new JSONObject();
        putTrace(trace, sourceTrace("MET Norway", "Locationforecast 2.0 / instant", "預報",
                receivedAt, curEntry.optString("time"), ""), "temp", "humidity", "dewPoint", "windDir", "windSpeed");
        putTrace(trace, sourceTrace("MET Norway", "Locationforecast 2.0 / next hours", "預報",
                receivedAt, curEntry.optString("time"), ""), "cond");
        putTrace(trace, sourceTrace("MET Norway", "Locationforecast 2.0 / timeseries", "從分時預報整理",
                receivedAt, "", ""), "daily", "highLow", "hourly", "rainToday");
        if ("—".equals(todayRainStr)) addExtraRainTrace(trace, omExtras);
        putTrace(trace, sourceTrace("App", "太陽時刻計算", "依座標估算", 0, "", ""), "sunrise", "sunset");
        addAirTrace(trace, aqiCur);
        out.put("provenance", trace);
        return out;
    }

    private static JSONObject parseMetHourItem(JSONObject entry, SimpleDateFormat hmFmt, boolean isNow) throws Exception {
        long ms = parseIsoTime(entry.optString("time", ""));
        String hm = ms > 0 ? hmFmt.format(new Date(ms)) : "--:--";
        JSONObject d = entry.optJSONObject("data");
        JSONObject det = d.optJSONObject("instant").optJSONObject("details");
        String temp = det.isNull("air_temperature") ? "—" : String.valueOf(Math.round(det.optDouble("air_temperature")));
        JSONObject n1 = d.optJSONObject("next_1_hours");
        if (n1 == null) n1 = d.optJSONObject("next_6_hours");
        String sc = n1 != null && n1.optJSONObject("summary") != null ? n1.optJSONObject("summary").optString("symbol_code", "cloudy") : "cloudy";
        String pop = "—";
        if (n1 != null && n1.optJSONObject("details") != null) {
            JSONObject det1 = n1.optJSONObject("details");
            if (!det1.isNull("precipitation_amount")) {
                double amt = det1.optDouble("precipitation_amount", 0);
                pop = amt < 0.05 ? "0" : String.format(Locale.US, "%.1f", amt);
            } else if (!det1.isNull("probability_of_precipitation")) {
                pop = String.valueOf(Math.round(det1.optDouble("probability_of_precipitation")));
            }
        }
        return makeHourItem(hm, temp, pop, metSymbolToInfo(sc)[1], isNow);
    }

    private static JSONObject fetchCwa(Context ctx, JSONObject cfg, JSONObject city) throws Exception {
        String key = cfg.optString("cwaKey", "").trim();
        if (key.isEmpty()) throw new Exception("尚未設定 CWA API Key");
        String county = city.optString("cwaCounty", "");
        String dist = city.optString("cwaDistrict", "");
        if (county.isEmpty()) throw new Exception("此城市非台灣縣市，請改用 Open-Meteo 或 MET Norway");

        JSONObject twData = loadTownshipsJson(ctx);
        JSONObject dsMap = twData.optJSONObject("cwaDatasets");
        JSONObject dsObj = dsMap != null ? dsMap.optJSONObject(county) : null;
        String ds3 = (dsObj != null && !dist.isEmpty()) ? dsObj.optString("d3", "F-D0047-089") : "F-D0047-089";
        String ds7 = (dsObj != null && !dist.isEmpty()) ? dsObj.optString("d7", "F-D0047-091") : "F-D0047-091";
        String fdLoc = (!dist.isEmpty() && dsObj != null) ? dist : county;

        String encKey = URLEncoder.encode(key, "UTF-8");
        String encCounty = URLEncoder.encode(county, "UTF-8");
        String encFdLoc = URLEncoder.encode(fdLoc, "UTF-8");

        String raw36 = httpGet("https://opendata.cwa.gov.tw/api/v1/rest/datastore/F-C0032-001?Authorization=" + encKey + "&locationName=" + encCounty, UA_DEFAULT);
        long received36 = System.currentTimeMillis();
        JSONObject d36 = new JSONObject(raw36);
        if ("false".equals(d36.optString("success"))) throw new Exception("CWA API Key 驗證失敗");

        String raw3d = null, raw7d = null;
        long received3 = 0, received7 = 0;
        try {
            raw3d = httpGet("https://opendata.cwa.gov.tw/api/v1/rest/datastore/" + ds3 + "?Authorization=" + encKey + "&LocationName=" + encFdLoc, UA_DEFAULT);
            received3 = System.currentTimeMillis();
        } catch (Exception ignored) {}
        try {
            raw7d = httpGet("https://opendata.cwa.gov.tw/api/v1/rest/datastore/" + ds7 + "?Authorization=" + encKey + "&LocationName=" + encFdLoc, UA_DEFAULT);
            received7 = System.currentTimeMillis();
        } catch (Exception ignored) {}

        JSONObject aqiCur = fetchAirQuality(city.optDouble("lat", 25.033), city.optDouble("lon", 121.5654));
        JSONArray alerts = fetchAllAlerts(cfg, city);

        JSONObject loc36 = d36.optJSONObject("records").optJSONArray("location").optJSONObject(0);
        String wx36 = getCwa36Elem(loc36, "Wx", "多雲");
        String pop36 = getCwa36Elem(loc36, "PoP", "—");
        String min36 = getCwa36Elem(loc36, "MinT", "20");
        String max36 = getCwa36Elem(loc36, "MaxT", "25");

        JSONObject loc3 = extractFDLocation(raw3d);
        JSONArray elems3d = fdElements(loc3);
        JSONObject elT = findFDElement(elems3d, "溫度", "T");
        JSONObject elAT = findFDElement(elems3d, "體感溫度", "AT");
        JSONObject elRH = findFDElement(elems3d, "相對濕度", "RH");
        JSONObject elTd = findFDElement(elems3d, "露點溫度", "Td");
        JSONObject elWS = findFDElement(elems3d, "風速", "WS");
        JSONObject elWD = findFDElement(elems3d, "風向", "WD");
        JSONObject elPoP = findFDElement(elems3d, "降雨機率", "PoP");
        JSONObject elWx = findFDElement(elems3d, "天氣現象", "Wx");

        String curTemp = firstFDVal(elT, "Temperature", "value");
        boolean estimatedTemp = curTemp.isEmpty();
        if (curTemp.isEmpty()) curTemp = String.valueOf(Math.round((parseDoubleOr(min36, 20) + parseDoubleOr(max36, 25)) / 2.0));
        String curFeels = firstFDVal(elAT, "ApparentTemperature", "value");
        String curRH = firstFDVal(elRH, "RelativeHumidity", "value");
        String curTd = firstFDVal(elTd, "DewPoint", "value");
        String curWS = firstFDVal(elWS, "WindSpeed", "value");
        String curWD = firstFDVal(elWD, "WindDirection", "value");

        int intervalHrs = 3;
        JSONArray pastHourly = new JSONArray();
        JSONArray futureHourly = new JSONArray();
        if (elT != null) {
            JSONArray times = elT.optJSONArray("Time") != null ? elT.optJSONArray("Time") : elT.optJSONArray("time");
            if (times != null && times.length() >= 2) {
                long t0 = parseIsoTime(optAny(times.optJSONObject(0), "DataTime", "StartTime", "dataTime", "startTime"));
                long t1 = parseIsoTime(optAny(times.optJSONObject(1), "DataTime", "StartTime", "dataTime", "startTime"));
                if (t0 > 0 && t1 > t0) {
                    int diffH = (int) Math.round((t1 - t0) / 3600000.0);
                    if (diffH == 1 || diffH == 3) intervalHrs = diffH;
                }
            }
            if (times != null) {
                long now = System.currentTimeMillis();
                int firstFuture = 0;
                for (int i = 0; i < times.length(); i++) {
                    long ms = parseIsoTime(optAny(times.optJSONObject(i), "DataTime", "StartTime", "dataTime", "startTime"));
                    if (ms >= now - (intervalHrs * 3600000L / 2)) { firstFuture = i; break; }
                }
                for (int i = Math.max(0, firstFuture - 6); i < firstFuture; i++) {
                    futureOrPastCwa(pastHourly, times, elT, elPoP, elWx, i, wx36, pop36, false);
                }
                for (int i = firstFuture; i < Math.min(firstFuture + 24, times.length()); i++) {
                    futureOrPastCwa(futureHourly, times, elT, elPoP, elWx, i, wx36, pop36, i == firstFuture);
                }
            }
        }

        JSONObject loc7 = extractFDLocation(raw7d);
        JSONArray elems7d = fdElements(loc7);
        JSONObject elMax7 = findFDElement(elems7d, "最高溫度", "MaxT");
        JSONObject elMin7 = findFDElement(elems7d, "最低溫度", "MinT");
        JSONObject elPoP7 = findFDElement(elems7d, "降雨機率", "PoP");
        JSONObject elWx7 = findFDElement(elems7d, "天氣現象", "Wx");

        Map<String, int[]> dTemps = new LinkedHashMap<>();
        Map<String, Integer> dPops = new LinkedHashMap<>();
        Map<String, String> dIcons = new LinkedHashMap<>();
        if (elMax7 != null) {
            JSONArray times = elMax7.optJSONArray("Time") != null ? elMax7.optJSONArray("Time") : elMax7.optJSONArray("time");
            if (times != null) {
                for (int i = 0; i < times.length(); i++) {
                    JSONObject tObj = times.optJSONObject(i);
                    String dt = optAny(tObj, "StartTime", "startTime");
                    if (dt.length() < 10) continue;
                    dt = dt.substring(0, 10);
                    int maxV = (int) Math.round(parseDoubleOr(getFDValAt(elMax7, i, "MaxTemperature"), parseDoubleOr(max36, 25)));
                    int minV = (int) Math.round(parseDoubleOr(getFDValAt(elMin7, i, "MinTemperature"), parseDoubleOr(min36, 20)));
                    int popV = (int) Math.round(parseDoubleOr(getFDValAt(elPoP7, i, "ProbabilityOfPrecipitation"), -1));
                    String wxV = getFDValAt(elWx7, i, "Weather");
                    if (wxV.isEmpty()) wxV = wx36;

                    int[] mm = dTemps.get(dt);
                    if (mm == null) {
                        dTemps.put(dt, new int[]{minV, maxV});
                        dPops.put(dt, popV);
                        dIcons.put(dt, cwaTextToIcon(wxV));
                    } else {
                        mm[0] = Math.min(mm[0], minV);
                        mm[1] = Math.max(mm[1], maxV);
                        if (popV > dPops.get(dt)) dPops.put(dt, popV);
                    }
                }
            }
        }
        JSONArray daily = new JSONArray();
        int dc = 0;
        for (Map.Entry<String, int[]> en : dTemps.entrySet()) {
            if (dc++ >= 7) break;
            JSONObject d = new JSONObject();
            d.put("date", en.getKey());
            d.put("icon", dIcons.get(en.getKey()));
            d.put("min", en.getValue()[0]);
            d.put("max", en.getValue()[1]);
            int p = dPops.get(en.getKey());
            d.put("pop", p < 0 ? "—" : String.valueOf(p));
            daily.put(d);
        }

        String aqiVal = (aqiCur != null && !aqiCur.isNull("us_aqi")) ? String.valueOf(Math.round(aqiCur.optDouble("us_aqi"))) : "—";
        String uvVal = (aqiCur != null && !aqiCur.isNull("uv_index")) ? String.format(Locale.US, "%.1f", aqiCur.optDouble("uv_index")) : "—";

        JSONObject current = new JSONObject();
        current.put("temp", roundStrOrDash(curTemp));
        current.put("feels", curFeels.isEmpty() ? "—" : roundStrOrDash(curFeels));
        current.put("cond", wx36);
        current.put("icon", cwaTextToIcon(wx36));
        current.put("pop", pop36.isEmpty() ? "—" : pop36);
        current.put("humidity", curRH.isEmpty() ? "—" : roundStrOrDash(curRH));
        current.put("dewPoint", curTd.isEmpty() ? "—" : roundStrOrDash(curTd));
        current.put("windDir", curWD.isEmpty() ? "—" : curWD);
        current.put("windSpeed", curWS.isEmpty() ? "—" : curWS);
        current.put("aqi", aqiVal);
        current.put("aqiLabel", aqiLabel(aqiVal));
        current.put("uv", uvVal);
        current.put("uvLabel", uvLabel(uvVal));
        double cwaLat = city.optDouble("lat", 25.033);
        double cwaLon = city.optDouble("lon", 121.5654);
        JSONObject omExtras = fetchOpenMeteoCurrentExtras(cwaLat, cwaLon);
        current.put("pressure", omExtras.optString("pressure", "—"));
        current.put("visibility", omExtras.optString("visibility", "—"));
        current.put("rainToday", omExtras.optString("rainToday", "—"));
        calcSunTimes(cwaLat, cwaLon, current);

        JSONObject out = new JSONObject();
        out.put("sourceKey", "cwa");
        out.put("sourceName", "CWA 中央氣象署");
        out.put("attribution", "來源：中央氣象署 CWA");
        out.put("hourlyIntervalHours", intervalHrs);
        out.put("current", current);
        out.put("pastHourly", pastHourly);
        out.put("futureHourly", futureHourly);
        out.put("forecastZone", "Asia/Taipei");
        out.put("rainPeriods", cwaRainPeriods(elPoP));
        out.put("daily", daily);
        out.put("alerts", alerts);
        JSONObject trace = new JSONObject();
        String returned3 = loc3 == null ? "" : optAny(loc3, "LocationName", "locationName");
        String returned7 = loc7 == null ? "" : optAny(loc7, "LocationName", "locationName");
        String returned36 = optAny(loc36, "locationName", "LocationName");
        putTrace(trace, cwaFieldTrace(ds3, elT, received3, returned3), "temp");
        putTrace(trace, cwaFieldTrace(ds3, elAT, received3, returned3), "feels");
        putTrace(trace, cwaFieldTrace(ds3, elRH, received3, returned3), "humidity");
        putTrace(trace, cwaFieldTrace(ds3, elTd, received3, returned3), "dewPoint");
        putTrace(trace, cwaFieldTrace(ds3, elWD, received3, returned3), "windDir");
        putTrace(trace, cwaFieldTrace(ds3, elWS, received3, returned3), "windSpeed");
        if (estimatedTemp) {
            boolean usesDefaults = !Double.isFinite(parseDoubleOr(getCwa36Elem(loc36, "MinT", ""), Double.NaN))
                    || !Double.isFinite(parseDoubleOr(getCwa36Elem(loc36, "MaxT", ""), Double.NaN));
            String lowTime = weatherRecordTime(firstCwa36Period(loc36, "MinT"));
            String highTime = weatherRecordTime(firstCwa36Period(loc36, "MaxT"));
            putTrace(trace, sourceTrace("App", "F-C0032-001 / 縣市高低溫平均",
                    usesDefaults ? "估算，含程式預設值" : "估算，非目前溫度", received36,
                    !usesDefaults && lowTime.equals(highTime) ? lowTime : "", returned36), "temp");
        }
        JSONObject conditionTrace = sourceTrace("CWA", "F-C0032-001", "縣市預報", received36,
                weatherRecordTime(firstCwa36Period(loc36, "Wx")), returned36);
        if (firstCwa36Period(loc36, "Wx") == null
                || getCwa36Elem(loc36, "Wx", "").trim().isEmpty()) {
            conditionTrace.put("kind", "缺值時使用程式預設描述");
        }
        putTrace(trace, conditionTrace, "cond");
        putTrace(trace, sourceTrace("CWA", ds3, "分時預報；逐時降雨缺值可取縣市 36 小時預報", received3, "", returned3), "hourly");
        putTrace(trace, sourceTrace("CWA", ds3, "分段降雨預報", received3, "", returned3), "rain");
        putTrace(trace, sourceTrace("CWA", ds7, "每日預報；高低溫缺值仍可能使用備援或預設值",
                received7, "", returned7), "daily", "highLow");
        addAirTrace(trace, aqiCur);
        addExtraRainTrace(trace, omExtras);
        putTrace(trace, sourceTrace("App", "太陽時刻計算", "依座標估算", 0, "", ""), "sunrise", "sunset");
        out.put("provenance", trace);
        return out;
    }

    private static JSONArray openMeteoRainPeriods(JSONArray times, JSONArray pops, String zone) throws Exception {
        JSONArray periods = new JSONArray();
        ZoneId zoneId;
        try {
            zoneId = ZoneId.of(zone);
        } catch (DateTimeException e) {
            return periods;
        }
        for (int i = 0; i < times.length(); i++) {
            double pop = pops.optDouble(i, Double.NaN);
            if (!(pop >= 0 && pop <= 100)) continue;
            try {
                long end = LocalDateTime.parse(times.optString(i)).atZone(zoneId).toInstant().toEpochMilli();
                addRainPeriod(periods, end - 3_600_000L, end, pop);
            } catch (DateTimeException ignored) {
                // A malformed timestamp cannot be matched to a forecast period.
            }
        }
        return periods;
    }

    private static JSONArray cwaRainPeriods(JSONObject element) throws Exception {
        JSONArray periods = new JSONArray();
        JSONArray times = element == null ? null : element.optJSONArray("Time");
        if (times == null && element != null) times = element.optJSONArray("time");
        if (times == null) return periods;
        for (int i = 0; i < times.length(); i++) {
            JSONObject period = times.optJSONObject(i);
            if (period == null) continue;
            long start = parseIsoTime(optAny(period, "StartTime", "startTime"));
            long end = parseIsoTime(optAny(period, "EndTime", "endTime"));
            double pop = parseDoubleOr(getFDValAt(element, i, "ProbabilityOfPrecipitation"), Double.NaN);
            if (start > 0 && end > start && pop >= 0 && pop <= 100) {
                addRainPeriod(periods, start, end, pop);
            }
        }
        return periods;
    }

    private static void addRainPeriod(JSONArray periods, long start, long end, double pop) throws Exception {
        periods.put(new JSONObject().put("start", start).put("end", end).put("pop", pop));
    }

    private static void futureOrPastCwa(JSONArray arr, JSONArray times, JSONObject elT, JSONObject elPoP, JSONObject elWx,
                                        int i, String wx36, String pop36, boolean isNow) throws Exception {
        String dt = optAny(times.optJSONObject(i), "DataTime", "StartTime", "dataTime", "startTime");
        String hm = dt.length() >= 16 ? dt.substring(11, 16) : "--:--";
        String tVal = roundStrOrDash(getFDValAt(elT, i, "Temperature"));
        String pVal = getFDValAt(elPoP, i, "ProbabilityOfPrecipitation");
        if (pVal.isEmpty()) pVal = pop36;
        else pVal = roundStrOrDash(pVal);
        String wVal = getFDValAt(elWx, i, "Weather");
        if (wVal.isEmpty()) wVal = wx36;
        arr.put(makeHourItem(hm, tVal, pVal, cwaTextToIcon(wVal), isNow));
    }

    private static JSONObject makeHourItem(String time, String temp, String pop, String icon, boolean isNow) throws Exception {
        JSONObject o = new JSONObject();
        o.put("time", time);
        o.put("temp", temp);
        o.put("pop", pop);
        o.put("icon", icon);
        o.put("isNow", isNow);
        return o;
    }

    // Helpers
    private static String getCwa36Elem(JSONObject loc, String name, String def) {
        if (loc == null) return def;
        JSONArray arr = loc.optJSONArray("weatherElement");
        if (arr == null) return def;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject e = arr.optJSONObject(i);
            if (e != null && name.equals(e.optString("elementName"))) {
                JSONArray t = e.optJSONArray("time");
                if (t != null && t.length() > 0) {
                    JSONObject p = t.optJSONObject(0).optJSONObject("parameter");
                    if (p != null) return p.optString("parameterName", def);
                }
            }
        }
        return def;
    }

    private static JSONObject extractFDLocation(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            JSONObject recs = new JSONObject(raw).optJSONObject("records");
            if (recs == null) return null;
            JSONArray locs = recs.optJSONArray("Locations") != null ? recs.optJSONArray("Locations") : recs.optJSONArray("locations");
            if (locs == null || locs.length() == 0) return null;
            JSONObject g = locs.optJSONObject(0);
            if (g == null) return null;
            JSONArray list = g.optJSONArray("Location") != null ? g.optJSONArray("Location") : g.optJSONArray("location");
            return list == null ? null : list.optJSONObject(0);
        } catch (Exception e) { return null; }
    }

    private static JSONArray fdElements(JSONObject location) {
        if (location == null) return new JSONArray();
        JSONArray elements = location.optJSONArray("WeatherElement");
        if (elements == null) elements = location.optJSONArray("weatherElement");
        return elements != null ? elements : new JSONArray();
    }

    private static JSONObject sourceTrace(String provider, String dataset, String kind, long receivedAt,
                                          String validTime, String returnedLocation) throws Exception {
        JSONObject trace = new JSONObject().put("provider", provider).put("dataset", dataset).put("kind", kind);
        if (receivedAt > 0) trace.put("receivedAt", receivedAt);
        if (!validTime.isEmpty()) trace.put("validTime", validTime);
        if (!returnedLocation.isEmpty()) trace.put("returnedLocation", returnedLocation);
        return trace;
    }

    private static void putTrace(JSONObject fields, JSONObject trace, String... keys) throws Exception {
        for (String key : keys) fields.put(key, trace);
    }

    private static void addAirTrace(JSONObject fields, JSONObject air) throws Exception {
        if (air == null) return;
        putTrace(fields, sourceTrace("Open-Meteo", "Air Quality / current", "空品預報",
                air.optLong("_receivedAt"), air.optString("time"), ""), "aqi", "uv");
    }

    private static void addExtraRainTrace(JSONObject fields, JSONObject extras) throws Exception {
        putTrace(fields, sourceTrace("Open-Meteo", "Forecast / daily precipitation_sum", "預估總雨量",
                extras.optLong("_receivedAt"), extras.optString("_rainDate"), ""), "rainToday");
    }

    private static JSONObject cwaFieldTrace(String dataset, JSONObject element, long receivedAt,
                                            String returnedLocation) throws Exception {
        JSONArray times = element == null ? null : element.optJSONArray("Time");
        if (times == null && element != null) times = element.optJSONArray("time");
        String field = element == null ? "" : optAny(element, "ElementName", "elementName");
        return sourceTrace("CWA", field.isEmpty() ? dataset : dataset + " / " + field, "預報",
                receivedAt, weatherRecordTime(times == null ? null : times.optJSONObject(0)), returnedLocation);
    }

    private static JSONObject firstCwa36Period(JSONObject location, String field) {
        JSONArray elements = location == null ? null : location.optJSONArray("weatherElement");
        if (elements == null) return null;
        for (int i = 0; i < elements.length(); i++) {
            JSONObject element = elements.optJSONObject(i);
            if (element == null || !field.equals(element.optString("elementName"))) continue;
            JSONArray times = element.optJSONArray("time");
            return times == null ? null : times.optJSONObject(0);
        }
        return null;
    }

    private static String weatherRecordTime(JSONObject record) {
        if (record == null) return "";
        String start = optAny(record, "DataTime", "dataTime", "StartTime", "startTime");
        String end = optAny(record, "EndTime", "endTime");
        return start.isEmpty() || end.isEmpty() ? start : start + " → " + end;
    }

    private static JSONObject findFDElement(JSONArray elems, String zhKey, String enKey) {
        for (int i = 0; i < elems.length(); i++) {
            JSONObject e = elems.optJSONObject(i);
            if (e == null) continue;
            String n = optAny(e, "ElementName", "elementName");
            if (n.contains(zhKey) || n.equalsIgnoreCase(enKey)) return e;
        }
        return null;
    }

    private static String firstFDVal(JSONObject el, String key1, String key2) {
        return getFDValAt(el, 0, key1, key2);
    }

    private static String getFDValAt(JSONObject el, int idx, String... keys) {
        if (el == null) return "";
        JSONArray times = el.optJSONArray("Time") != null ? el.optJSONArray("Time") : el.optJSONArray("time");
        if (times == null || idx >= times.length()) return "";
        JSONObject t = times.optJSONObject(idx);
        if (t == null) return "";
        JSONArray evArr = t.optJSONArray("ElementValue") != null ? t.optJSONArray("ElementValue") : t.optJSONArray("elementValue");
        if (evArr == null || evArr.length() == 0) return "";
        JSONObject ev = evArr.optJSONObject(0);
        if (ev == null) return "";
        for (String k : keys) {
            if (ev.has(k) && !ev.isNull(k)) {
                String v = ev.optString(k, "").trim();
                if (!v.isEmpty() && !"-".equals(v)) return v;
            }
        }
        if (ev.length() > 0) {
            String firstKey = ev.keys().next();
            String v = ev.optString(firstKey, "").trim();
            if (!"-".equals(v)) return v;
        }
        return "";
    }

    private static String optAny(JSONObject o, String... keys) {
        if (o == null) return "";
        for (String k : keys) {
            if (o.has(k) && !o.isNull(k)) {
                String v = o.optString(k, "").trim();
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    private static double parseDoubleOr(String s, double def) {
        try { return Double.parseDouble(s); } catch (Exception e) { return def; }
    }

    private static String roundStrOrDash(String s) {
        try { return String.valueOf(Math.round(Double.parseDouble(s))); } catch (Exception e) { return "—"; }
    }

    private static String trimText(String s, int max) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    private static long parseIsoTime(String s) {
        if (s == null || s.isEmpty()) return 0;
        String[] fmts = {
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss"
        };
        for (String f : fmts) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(f, Locale.US);
                if (f.endsWith("'Z'")) sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(s);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {}
        }
        return 0;
    }

    public static String[] wmoToInfo(int code) {
        if (code == 0) return new String[]{"晴朗", "sun"};
        if (code <= 2) return new String[]{"晴時多雲", "partly"};
        if (code == 3) return new String[]{"陰天", "cloud"};
        if (code == 45 || code == 48) return new String[]{"有霧", "fog"};
        if (code >= 51 && code <= 67) return new String[]{"陣雨", "rain"};
        if (code >= 71 && code <= 77) return new String[]{"降雪", "snow"};
        if (code >= 80 && code <= 82) return new String[]{"短暫陣雨", "rain"};
        if (code >= 95) return new String[]{"雷雨", "thunder"};
        return new String[]{"多雲", "cloud"};
    }

    public static String[] metSymbolToInfo(String sym) {
        if (sym == null) return new String[]{"多雲", "cloud"};
        if (sym.contains("thunder")) return new String[]{"雷雨", "thunder"};
        if (sym.contains("snow") || sym.contains("sleet")) return new String[]{"降雪", "snow"};
        if (sym.contains("rain")) return new String[]{"陣雨", "rain"};
        if (sym.contains("fog")) return new String[]{"有霧", "fog"};
        if (sym.contains("partlycloudy") || sym.contains("fair")) return new String[]{"晴時多雲", "partly"};
        if (sym.contains("clearsky")) return new String[]{"晴朗", "sun"};
        return new String[]{"多雲", "cloud"};
    }

    public static String cwaTextToIcon(String wx) {
        if (wx == null) return "cloud";
        if (wx.contains("雷")) return "thunder";
        if (wx.contains("雨")) return "rain";
        if (wx.contains("霧")) return "fog";
        if (wx.contains("雪")) return "snow";
        if (wx.contains("晴") && wx.contains("雲")) return "partly";
        if (wx.contains("晴")) return "sun";
        return "cloud";
    }

    public static String degToDir(double deg) {
        String[] dirs = {"北", "東北", "東", "東南", "南", "西南", "西", "西北"};
        return dirs[(int) Math.round(((deg % 360) / 45.0)) % 8] + "風";
    }

    public static String aqiLabel(String aqiStr) {
        try {
            int a = Integer.parseInt(aqiStr);
            if (a <= 50) return "良好";
            if (a <= 100) return "普通";
            if (a <= 150) return "對敏感族群不健康";
            if (a <= 200) return "不健康";
            return "危害";
        } catch (Exception e) { return "—"; }
    }

    public static String uvLabel(String uvStr) {
        try {
            double u = Double.parseDouble(uvStr);
            if (u <= 2) return "低量級";
            if (u <= 5) return "中量級";
            if (u <= 7) return "高量級";
            if (u <= 10) return "過量級";
            return "危險級";
        } catch (Exception e) { return "—"; }
    }

    private static void fillSunTimes(JSONObject current, String riseIso, String setIso) throws Exception {
        String riseHm = (riseIso != null && riseIso.length() >= 16) ? riseIso.substring(11, 16) : "—";
        String setHm = (setIso != null && setIso.length() >= 16) ? setIso.substring(11, 16) : "—";
        current.put("sunrise", riseHm);
        current.put("sunset", setHm);
        String daylight = "—";
        if (!"—".equals(riseHm) && !"—".equals(setHm)) {
            try {
                int rMin = Integer.parseInt(riseHm.substring(0, 2)) * 60 + Integer.parseInt(riseHm.substring(3, 5));
                int sMin = Integer.parseInt(setHm.substring(0, 2)) * 60 + Integer.parseInt(setHm.substring(3, 5));
                int diff = sMin - rMin;
                if (diff > 0) {
                    daylight = String.format(Locale.US, "%02d:%02d", diff / 60, diff % 60);
                }
            } catch (Exception ignored) {}
        }
        current.put("daylight", daylight);
    }

    private static JSONObject fetchOpenMeteoCurrentExtras(double lat, double lon) {
        JSONObject res = new JSONObject();
        try {
            String url = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=surface_pressure,visibility&daily=precipitation_sum&timezone=auto&forecast_days=1",
                lat, lon);
            JSONObject root = new JSONObject(httpGet(url, UA_DEFAULT));
            res.put("_receivedAt", System.currentTimeMillis());
            JSONObject cur = root.optJSONObject("current");
            if (cur != null) {
                if (!cur.isNull("surface_pressure")) {
                    res.put("pressure", String.valueOf(Math.round(cur.optDouble("surface_pressure"))));
                }
                if (!cur.isNull("visibility")) {
                    res.put("visibility", String.valueOf(Math.round(cur.optDouble("visibility") / 1000.0)));
                }
            }
            JSONObject daily = root.optJSONObject("daily");
            JSONArray dates = daily == null ? null : daily.optJSONArray("time");
            if (dates != null) res.put("_rainDate", dates.optString(0));
            JSONArray dRain = daily != null ? daily.optJSONArray("precipitation_sum") : null;
            if (dRain != null && dRain.length() > 0 && !dRain.isNull(0)) {
                double amt = dRain.optDouble(0, 0);
                res.put("rainToday", amt < 0.05 ? "0" : String.format(Locale.US, "%.1f", amt));
            }
        } catch (Exception ignored) {}
        return res;
    }

    private static void calcSunTimes(double lat, double lon, JSONObject current) {
        try {
            Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Taipei"));
            if (lat < 21.5 || lat > 26.5 || lon < 118.0 || lon > 123.0) {
                int offsetHrs = (int) Math.round(lon / 15.0);
                String tzId = String.format(Locale.US, "GMT%+d", offsetHrs);
                cal = Calendar.getInstance(TimeZone.getTimeZone(tzId));
            }
            int dayOfYear = cal.get(Calendar.DAY_OF_YEAR);
            double tzHours = cal.getTimeZone().getRawOffset() / 3600000.0;
            double lngHour = lon / 15.0;
            double riseUtc = calcSunEventUtc(dayOfYear, lat, lon, lngHour, true);
            double setUtc = calcSunEventUtc(dayOfYear, lat, lon, lngHour, false);
            if (Double.isNaN(riseUtc) || Double.isNaN(setUtc)) {
                fillSunTimes(current, "", "");
                return;
            }
            double riseLocal = (riseUtc + tzHours + 24.0) % 24.0;
            double setLocal = (setUtc + tzHours + 24.0) % 24.0;
            int rMin = (int) Math.round(riseLocal * 60.0);
            int sMin = (int) Math.round(setLocal * 60.0);
            current.put("sunrise", String.format(Locale.US, "%02d:%02d", (rMin / 60) % 24, rMin % 60));
            current.put("sunset", String.format(Locale.US, "%02d:%02d", (sMin / 60) % 24, sMin % 60));
            int diff = sMin - rMin;
            if (diff < 0) diff += 1440;
            current.put("daylight", String.format(Locale.US, "%02d:%02d", diff / 60, diff % 60));
        } catch (Exception e) {
            try { fillSunTimes(current, "", ""); } catch (Exception ignored) {}
        }
    }

    private static double calcSunEventUtc(int n, double lat, double lon, double lngHour, boolean sunrise) {
        double t = n + ((sunrise ? 6.0 : 18.0) - lngHour) / 24.0;
        double m = (0.9856 * t) - 3.289;
        double l = m + (1.916 * Math.sin(Math.toRadians(m))) + (0.020 * Math.sin(Math.toRadians(2 * m))) + 282.634;
        l = (l % 360.0 + 360.0) % 360.0;
        double ra = Math.toDegrees(Math.atan(0.91764 * Math.tan(Math.toRadians(l))));
        ra = (ra % 360.0 + 360.0) % 360.0;
        double lQuadrant = Math.floor(l / 90.0) * 90.0;
        double raQuadrant = Math.floor(ra / 90.0) * 90.0;
        ra = (ra + (lQuadrant - raQuadrant)) / 15.0;
        double sinDec = 0.39782 * Math.sin(Math.toRadians(l));
        double cosDec = Math.cos(Math.asin(sinDec));
        double cosH = (Math.cos(Math.toRadians(90.833)) - (sinDec * Math.sin(Math.toRadians(lat)))) / (cosDec * Math.cos(Math.toRadians(lat)));
        if (cosH > 1.0 || cosH < -1.0) return Double.NaN;
        double h = sunrise ? (360.0 - Math.toDegrees(Math.acos(cosH))) : Math.toDegrees(Math.acos(cosH));
        h /= 15.0;
        double bigT = h + ra - (0.06571 * t) - 6.622;
        return (bigT - lngHour + 24.0) % 24.0;
    }
}
