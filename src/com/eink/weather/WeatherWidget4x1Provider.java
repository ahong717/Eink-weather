package com.eink.weather;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class WeatherWidget4x1Provider extends AppWidgetProvider {
    public static final String ACTION_REFRESH = "com.eink.weather.WIDGET_REFRESH";

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            updateOne(context, mgr, id);
        }
    }

    @Override
    public void onReceive(final Context context, Intent intent) {
        super.onReceive(context, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) {
            new Thread(() -> {
                if (WeatherRepository.getRemainingCooldownMinutes(context) == 0) {
                    WeatherRepository.fetchAndCache(context);
                }
                updateAll(context);
                WeatherWidget4x2Provider.updateAll(context);
            }).start();
        }
    }

    public static void updateAll(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, WeatherWidget4x1Provider.class));
        for (int id : ids) updateOne(ctx, mgr, id);
    }

    private static void updateOne(Context ctx, AppWidgetManager mgr, int id) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_4x1);
        JSONObject cfg = WeatherRepository.getConfig(ctx);
        JSONObject city = WeatherRepository.getActiveCity(cfg);
        JSONObject data = WeatherRepository.getCachedWeather(ctx, WeatherRepository.getActiveCacheKey(cfg));

        rv.setTextViewText(R.id.w41_city, city.optString("name", "台北市 大安區"));
        if (data != null) {
            JSONObject cur = data.optJSONObject("current");
            if (cur != null) {
                rv.setTextViewText(R.id.w41_temp, cur.optString("temp", "—") + "°");
                String hm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(data.optLong("updatedAt", 0)));
                rv.setTextViewText(R.id.w41_sub, cur.optString("cond", "—") + " · 降雨 " + cur.optString("pop", "—") + "% · " + hm);
            }
        } else {
            rv.setTextViewText(R.id.w41_temp, "--°");
            rv.setTextViewText(R.id.w41_sub, "點擊開啟更新");
        }

        Intent openIntent = new Intent(ctx, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(ctx, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.w41_root, openPi);

        Intent refIntent = new Intent(ctx, WeatherWidget4x1Provider.class).setAction(ACTION_REFRESH);
        PendingIntent refPi = PendingIntent.getBroadcast(ctx, 1, refIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.w41_refresh, refPi);

        mgr.updateAppWidget(id, rv);
    }
}
