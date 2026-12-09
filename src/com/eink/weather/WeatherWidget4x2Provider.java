package com.eink.weather;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class WeatherWidget4x2Provider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            updateOne(context, mgr, id);
        }
    }

    public static void updateAll(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, WeatherWidget4x2Provider.class));
        for (int id : ids) updateOne(ctx, mgr, id);
    }

    private static void updateOne(Context ctx, AppWidgetManager mgr, int id) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_4x2);
        JSONObject cfg = WeatherRepository.getConfig(ctx);
        JSONObject city = WeatherRepository.getActiveCity(cfg);
        JSONObject data = WeatherRepository.getCachedWeather(ctx, WeatherRepository.getActiveCacheKey(cfg));

        rv.setTextViewText(R.id.w42_city, city.optString("name", "台北市 大安區"));
        if (data != null) {
            JSONObject cur = data.optJSONObject("current");
            if (cur != null) {
                rv.setTextViewText(R.id.w42_temp, cur.optString("temp", "—") + "°");
                String hm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(data.optLong("updatedAt", 0)));
                rv.setTextViewText(R.id.w42_sub, cur.optString("cond", "—") + " · 體感 " + cur.optString("feels", "—") + "° · 降雨 " + cur.optString("pop", "—") + "% · " + hm);
            }
            JSONArray hourly = data.optJSONArray("futureHourly");
            if (hourly != null && hourly.length() > 0) {
                StringBuilder hb = new StringBuilder();
                for (int i = 0; i < Math.min(4, hourly.length()); i++) {
                    JSONObject h = hourly.optJSONObject(i);
                    if (i > 0) hb.append("  |  ");
                    hb.append(h.optString("time")).append(" ").append(h.optString("temp")).append("°");
                }
                rv.setTextViewText(R.id.w42_hourly, hb.toString());
            }
            JSONArray daily = data.optJSONArray("daily");
            if (daily != null && daily.length() > 0) {
                StringBuilder db = new StringBuilder();
                for (int i = 0; i < Math.min(3, daily.length()); i++) {
                    JSONObject d = daily.optJSONObject(i);
                    if (i > 0) db.append("  |  ");
                    String dt = d.optString("date", "");
                    String shortDt = dt.length() >= 10 ? dt.substring(5).replace('-', '/') : dt;
                    db.append(i == 0 ? "今" : shortDt).append(" ").append(d.optInt("min")).append("~").append(d.optInt("max")).append("°");
                }
                rv.setTextViewText(R.id.w42_daily, db.toString());
            }
        } else {
            rv.setTextViewText(R.id.w42_temp, "--°");
            rv.setTextViewText(R.id.w42_sub, "點擊開啟更新");
        }

        Intent openIntent = new Intent(ctx, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(ctx, 2, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.w42_root, openPi);

        Intent refIntent = new Intent(ctx, WeatherWidget4x1Provider.class).setAction(WeatherWidget4x1Provider.ACTION_REFRESH);
        PendingIntent refPi = PendingIntent.getBroadcast(ctx, 3, refIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.w42_refresh, refPi);

        mgr.updateAppWidget(id, rv);
    }
}
