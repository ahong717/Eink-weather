package com.eink.weather;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

public class LocationHelper {
    public interface Callback {
        void onResult(boolean ok, JSONObject cityObj, String noteOrError);
    }

    public static boolean hasPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isSystemLocationEnabled(Context ctx) {
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && lm != null) {
                return lm.isLocationEnabled();
            }
            return Settings.Secure.getInt(ctx.getContentResolver(), Settings.Secure.LOCATION_MODE, 0) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("MissingPermission")
    public static void locateCurrentCity(final Context ctx, final Callback cb) {
        if (!hasPermission(ctx)) {
            cb.onResult(false, null, "尚未授予 App 位置權限");
            return;
        }
        if (!isSystemLocationEnabled(ctx)) {
            cb.onResult(false, null, "LOCATION_DISABLED");
            return;
        }
        try {
            final LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                locateByIp(ctx, cb);
                return;
            }

            Location best = null;
            for (String p : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER}) {
                try {
                    if (lm.isProviderEnabled(p)) {
                        Location l = lm.getLastKnownLocation(p);
                        if (l != null && (best == null || l.getTime() > best.getTime())) {
                            best = l;
                        }
                    }
                } catch (Exception ignored) {}
            }

            if (best != null && (System.currentTimeMillis() - best.getTime()) < 15 * 60000L) {
                resolveCoordsToCity(ctx, best.getLatitude(), best.getLongitude(), "Wi-Fi 網路定位完成", cb);
                return;
            }

            String provider = null;
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                provider = LocationManager.NETWORK_PROVIDER;
            }

            if (provider == null) {
                if (best != null) {
                    resolveCoordsToCity(ctx, best.getLatitude(), best.getLongitude(), "Wi-Fi 網路定位完成", cb);
                } else {
                    // System network location provider is disabled/missing -> instant Wi-Fi IP fallback (<0.5s)
                    locateByIp(ctx, cb);
                }
                return;
            }

            final Location fallback = best;
            final boolean[] done = {false};
            final Handler handler = new Handler(Looper.getMainLooper());
            final LocationListener listener = new LocationListener() {
                @Override
                public void onLocationChanged(Location loc) {
                    if (done[0]) return;
                    done[0] = true;
                    try { lm.removeUpdates(this); } catch (Exception ignored) {}
                    resolveCoordsToCity(ctx, loc.getLatitude(), loc.getLongitude(), "Wi-Fi 網路定位完成", cb);
                }
                @Override public void onStatusChanged(String p, int s, Bundle b) {}
                @Override public void onProviderEnabled(String p) {}
                @Override public void onProviderDisabled(String p) {}
            };

            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper());
            handler.postDelayed(() -> {
                if (done[0]) return;
                done[0] = true;
                try { lm.removeUpdates(listener); } catch (Exception ignored) {}
                if (fallback != null) {
                    resolveCoordsToCity(ctx, fallback.getLatitude(), fallback.getLongitude(), "Wi-Fi 網路定位完成", cb);
                } else {
                    locateByIp(ctx, cb);
                }
            }, 5000);
        } catch (Exception e) {
            locateByIp(ctx, cb);
        }
    }

    public static void locateByIp(final Context ctx, final Callback cb) {
        new Thread(() -> {
            final Handler main = new Handler(Looper.getMainLooper());
            try {
                String raw = WeatherRepository.httpGet("http://ip-api.com/json/?lang=zh-TW", null);
                JSONObject j = new JSONObject(raw);
                if (!"success".equals(j.optString("status"))) {
                    throw new Exception("IP 定位失敗");
                }
                double lat = j.optDouble("lat", 25.033);
                double lon = j.optDouble("lon", 121.5654);
                String countryCode = j.optString("countryCode", "");
                String cityStr = j.optString("city", "");
                if ("TW".equalsIgnoreCase(countryCode)) {
                    main.post(() -> resolveCoordsToCity(ctx, lat, lon, "已透過 Wi-Fi IP 粗略定位（本機無 GPS）", cb));
                } else {
                    JSONObject city = new JSONObject();
                    city.put("id", "ip_" + cityStr);
                    city.put("name", cityStr.isEmpty() ? String.format(Locale.US, "%.2f, %.2f", lat, lon) : cityStr);
                    city.put("cwaCounty", "");
                    city.put("cwaDistrict", "");
                    city.put("lat", lat);
                    city.put("lon", lon);
                    main.post(() -> cb.onResult(true, city, "已透過 Wi-Fi IP 粗略定位"));
                }
            } catch (Exception e) {
                main.post(() -> cb.onResult(false, null, "Wi-Fi IP 定位失敗：" + e.getMessage()));
            }
        }).start();
    }

    private static void resolveCoordsToCity(Context ctx, double lat, double lon, String note, Callback cb) {
        try {
            JSONObject tw = WeatherRepository.loadTownshipsJson(ctx);
            JSONArray list = tw.optJSONArray("townships");
            JSONObject bestTown = null;
            double bestDistKm = Double.MAX_VALUE;
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject t = list.optJSONObject(i);
                    if (t == null) continue;
                    double dLat = lat - t.optDouble("lat");
                    double dLon = lon - t.optDouble("lon");
                    double approxKm = Math.sqrt(dLat * dLat * 111.0 * 111.0 + dLon * dLon * 101.0 * 101.0);
                    if (approxKm < bestDistKm) {
                        bestDistKm = approxKm;
                        bestTown = t;
                    }
                }
            }

            JSONObject city = new JSONObject();
            if (bestTown != null && bestDistKm < 45.0) {
                String county = bestTown.optString("c");
                String dist = bestTown.optString("d");
                String display = county.replace("臺", "台") + " " + dist;
                city.put("id", "loc_" + bestTown.optString("z") + "_" + dist);
                city.put("name", display);
                city.put("cwaCounty", county);
                city.put("cwaDistrict", dist);
                city.put("lat", lat);
                city.put("lon", lon);
                cb.onResult(true, city, note);
                return;
            }

            String name = String.format(Locale.US, "%.2f, %.2f", lat, lon);
            try {
                Geocoder geo = new Geocoder(ctx, Locale.TRADITIONAL_CHINESE);
                List<Address> addrs = geo.getFromLocation(lat, lon, 1);
                if (addrs != null && !addrs.isEmpty()) {
                    Address a = addrs.get(0);
                    String admin = a.getAdminArea() != null ? a.getAdminArea() : "";
                    String loc = a.getLocality() != null ? a.getLocality() : (a.getSubAdminArea() != null ? a.getSubAdminArea() : "");
                    if (!admin.isEmpty() || !loc.isEmpty()) {
                        name = (admin + " " + loc).trim();
                    }
                }
            } catch (Exception ignored) {}

            city.put("id", "loc_current");
            city.put("name", name);
            city.put("cwaCounty", "");
            city.put("cwaDistrict", "");
            city.put("lat", lat);
            city.put("lon", lon);
            cb.onResult(true, city, note);
        } catch (Exception e) {
            cb.onResult(false, null, e.getMessage());
        }
    }
}
