package com.eink.weather;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import javax.xml.parsers.DocumentBuilderFactory;

final class WeatherAlerts {
    static final long REFRESH_MS = 10 * 60_000L;
    private static final String FEED = "https://alerts.ncdr.nat.gov.tw/JSONAtomFeed.ashx";
    private static final String CAP_ROOT = "https://alerts.ncdr.nat.gov.tw/Capstorage/CWA/";
    private static final String SOURCE = "CWA 中央氣象署／NCDR 民生示警";
    private static final AtomicBoolean refreshing = new AtomicBoolean();
    private static volatile Snapshot snapshot = new Snapshot(0, 0, "unchecked", new ArrayList<>());
    private static JSONObject geocodes;

    private static final class Snapshot {
        final long checkedAt;
        final long receivedAt;
        final String status;
        final List<Warning> warnings;

        Snapshot(long checkedAt, long receivedAt, String status, List<Warning> warnings) {
            this.checkedAt = checkedAt;
            this.receivedAt = receivedAt;
            this.status = status;
            this.warnings = warnings;
        }
    }

    private static final class Warning {
        final Set<String> codes;
        final long effective;
        final long expires;
        final JSONObject data;

        Warning(Set<String> codes, long effective, long expires, JSONObject data) {
            this.codes = codes;
            this.effective = effective;
            this.expires = expires;
            this.data = data;
        }
    }

    static boolean beginRefresh() {
        long age = System.currentTimeMillis() - snapshot.checkedAt;
        return (age < 0 || age >= REFRESH_MS) && refreshing.compareAndSet(false, true);
    }

    static JSONObject forCity(Context context, JSONObject city) {
        JSONObject result = new JSONObject();
        Snapshot current = snapshot;
        JSONArray items = new JSONArray();
        try {
            String county = city.optString("cwaCounty").trim().replace('台', '臺');
            String district = city.optString("cwaDistrict").trim().replace('台', '臺');
            JSONObject towns = geocodes(context).optJSONObject(county);
            String code = towns == null ? "" : towns.optString(district);
            String status = code.isEmpty() ? "unsupported" : current.status;
            if (!code.isEmpty()) {
                long now = System.currentTimeMillis();
                String countyCode = towns.optString("");
                for (Warning warning : current.warnings) {
                    if (warning.effective <= now && now < warning.expires
                            && (warning.codes.contains(code) || warning.codes.contains(countyCode))) {
                        items.put(warning.data);
                    }
                }
            }
            result.put("cityId", city.optString("id"));
            result.put("location", city.optString("name"));
            result.put("source", SOURCE);
            result.put("checkedAt", current.checkedAt);
            result.put("receivedAt", current.receivedAt);
            result.put("status", status);
            result.put("items", items);
        } catch (Exception e) {
            Log.w("EinkWeather", "Cannot resolve alert location", e);
        }
        return result;
    }

    private static synchronized JSONObject geocodes(Context context) throws Exception {
        if (geocodes == null) {
            try (InputStream input = context.getAssets().open("tw_alert_geocodes.json")) {
                byte[] buffer = new byte[4096];
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                int length;
                while ((length = input.read(buffer)) != -1) bytes.write(buffer, 0, length);
                geocodes = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            }
        }
        return geocodes;
    }

    static void refresh(BooleanSupplier foreground) {
        long now = System.currentTimeMillis();
        try {
            if (!foreground.getAsBoolean()) return;
            JSONArray entries = new JSONObject(WeatherRepository.httpGet(FEED, null)).getJSONArray("entry");
            List<Document> messages = new ArrayList<>();
            boolean incomplete = false;
            for (int i = 0; i < entries.length(); i++) {
                if (!foreground.getAsBoolean()) return;
                JSONObject row = entries.getJSONObject(i);
                JSONObject link = row.optJSONObject("link");
                String url = link == null ? "" : link.optString("@href");
                if (!url.startsWith(CAP_ROOT) || !url.endsWith(".cap")
                        || !"Actual".equals(row.optString("status"))) continue;
                long expiry = feedTime(row.optString("expires"));
                // Cancellations can invalidate entries that still have a future expiry.
                if (expiry > 0 && expiry <= now && !"Cancel".equals(row.optString("msgType"))) continue;
                try {
                    String xml = WeatherRepository.httpGetWithoutRedirects(url);
                    if (xml.contains("<!DOCTYPE")) throw new IllegalArgumentException("Unexpected CAP doctype");
                    if (xml.startsWith("\uFEFF")) xml = xml.substring(1);
                    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                    factory.setExpandEntityReferences(false);
                    Document document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
                    Element root = document.getDocumentElement();
                    if (!"alert".equals(root.getNodeName()) || !row.getString("id").equals(value(root, "identifier"))) {
                        throw new IllegalArgumentException("Unexpected CAP identifier");
                    }
                    messages.add(document);
                } catch (Exception e) {
                    incomplete = true;
                    Log.w("EinkWeather", "Cannot read CWA CAP: " + e.getClass().getSimpleName());
                }
            }

            Set<String> replaced = new HashSet<>();
            List<Warning> warnings = new ArrayList<>();
            for (Document document : messages) {
                Element message = document.getDocumentElement();
                String type = value(message, "msgType");
                if (!"Actual".equals(value(message, "status")) || !"Public".equals(value(message, "scope"))
                        || (!"Update".equals(type) && !"Cancel".equals(type))) continue;
                for (String reference : value(message, "references").split("\\s+")) {
                    String[] fields = reference.split(",", -1);
                    if (fields.length == 3 && fields[0].equals(value(message, "sender"))) {
                        replaced.add(fields[0] + "," + fields[1]);
                    }
                }
            }
            for (Document document : messages) {
                Element message = document.getDocumentElement();
                String type = value(message, "msgType");
                if (!"Actual".equals(value(message, "status")) || !"Public".equals(value(message, "scope"))
                        || (!"Alert".equals(type) && !"Update".equals(type))
                        || replaced.contains(value(message, "sender") + "," + value(message, "identifier"))) continue;
                for (Element info : children(message, "info")) {
                    String language = value(info, "language");
                    if (!language.isEmpty() && !"zh-TW".equalsIgnoreCase(language)) continue;
                    if (!"Met".equals(value(info, "category"))) continue;
                    String effective = value(info, "effective");
                    if (effective.isEmpty()) effective = value(message, "sent");
                    String expires = value(info, "expires");
                    long start = capTime(effective);
                    long end = capTime(expires);
                    if (end > 0 && end <= now) continue;
                    Set<String> codes = new HashSet<>();
                    for (Element area : children(info, "area")) {
                        boolean supported = false;
                        for (Element geocode : children(area, "geocode")) {
                            String code = value(geocode, "value");
                            if ("Taiwan_Geocode_103".equals(value(geocode, "valueName")) && code.matches("[0-9]{7}")) {
                                supported = true;
                                codes.add(code);
                            }
                        }
                        if (!supported) incomplete = true;
                    }
                    if (start == 0 || end == 0 || codes.isEmpty()) {
                        incomplete = true;
                        continue;
                    }
                    String description = value(info, "description");
                    String headline = value(info, "headline");
                    JSONObject item = new JSONObject();
                    item.put("title", headline.isEmpty() ? value(info, "event") : headline);
                    item.put("source", SOURCE);
                    item.put("timeRange", effective.substring(5, 16).replace('T', ' ')
                            + " ~ " + expires.substring(5, 16).replace('T', ' '));
                    item.put("desc", description.length() > 60 ? description.substring(0, 60) + "…" : description);
                    item.put("fullDesc", description);
                    item.put("expiresAt", end);
                    warnings.add(new Warning(codes, start, end, item));
                }
            }
            snapshot = new Snapshot(now, System.currentTimeMillis(), incomplete ? "partial" : "ok", warnings);
        } catch (Exception e) {
            Snapshot previous = snapshot;
            snapshot = new Snapshot(now, previous.receivedAt, "failed", previous.warnings);
            Log.w("EinkWeather", "CWA alerts check failed", e);
        } finally {
            refreshing.set(false);
        }
    }

    private static long feedTime(String time) {
        try {
            SimpleDateFormat parser = new SimpleDateFormat("yyyy/M/d a h:mm:ss", Locale.TAIWAN);
            parser.setLenient(false);
            parser.setTimeZone(TimeZone.getTimeZone("Asia/Taipei"));
            return parser.parse(time).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static long capTime(String value) {
        try {
            return OffsetDateTime.parse(value).toInstant().toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element && name.equals(node.getNodeName())) result.add((Element) node);
        }
        return result;
    }

    private static String value(Element parent, String name) {
        List<Element> elements = children(parent, name);
        return elements.isEmpty() ? "" : elements.get(0).getTextContent().trim();
    }
}
