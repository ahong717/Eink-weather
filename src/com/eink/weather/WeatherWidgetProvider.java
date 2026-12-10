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

import java.time.LocalDate;

public abstract class WeatherWidgetProvider extends AppWidgetProvider {
    private static final int[] HOUR_IDS = {
        R.id.widget_hour_1, R.id.widget_hour_2, R.id.widget_hour_3, R.id.widget_hour_4
    };

    static void update(Context context, WeatherWidgetProvider provider) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, provider.getClass()));
        if (ids.length > 0) provider.onUpdate(context, manager, ids);
    }

    public static void updateAllWidgets(Context context) {
        update(context, new WeatherWidget4x1Provider());
        update(context, new WeatherWidget4x2Provider());
        update(context, new WeatherWidget2x2Provider());
    }

    static void render(Context context, AppWidgetManager manager, int[] ids, int layout,
                       int root, boolean showHours) {
        JSONObject config = WeatherRepository.getConfig(context);
        JSONObject city = WeatherRepository.getActiveCity(config);
        JSONObject data = WeatherRepository.getCachedWeather(context, WeatherRepository.getActiveCacheKey(config));
        JSONObject current = data == null ? null : data.optJSONObject("current");
        JSONObject today = findToday(data);
        JSONArray hourly = data == null ? null : data.optJSONArray("futureHourly");
        PendingIntent open = PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        for (int id : ids) {
            RemoteViews views = new RemoteViews(context.getPackageName(), layout);
            views.setTextViewText(R.id.widget_city, city == null ? "天氣" : city.optString("name", "天氣"));
            views.setTextViewText(R.id.widget_temperature, value(current, "temp", "°"));
            views.setTextViewText(R.id.widget_today, "高 " + value(today, "max", "°") + "  低 " + value(today, "min", "°"));
            boolean rainAmount = data != null && !"%".equals(data.optString("popUnit", "%"));
            String unifiedPop = value(current, "pop", "%");
            if ("—".equals(unifiedPop)) unifiedPop = value(today, "pop", "%");
            views.setTextViewText(R.id.widget_rain, rainAmount ? "今日雨量 " + value(today, "pop", " mm")
                    : "今日最高降雨 " + unifiedPop);
            views.setImageViewResource(R.id.widget_condition, icon(current == null ? "" : current.optString("icon")));
            views.setContentDescription(R.id.widget_condition, current == null ? "尚無天氣" : current.optString("cond", "天氣"));
            if (showHours) {
                for (int i = 0; i < HOUR_IDS.length; i++) {
                    JSONObject hour = hourly == null ? null : hourly.optJSONObject(i);
                    views.setTextViewText(HOUR_IDS[i], hour == null ? "—" :
                            hour.optString("time", "—") + "\n" + value(hour, "temp", "°"));
                }
            }
            views.setOnClickPendingIntent(root, open);
            manager.updateAppWidget(id, views);
        }
    }

    private static JSONObject findToday(JSONObject data) {
        JSONArray days = data == null ? null : data.optJSONArray("daily");
        if (days == null) return null;
        String date = LocalDate.now().toString();
        for (int i = 0; i < days.length(); i++) {
            JSONObject day = days.optJSONObject(i);
            if (day != null && date.equals(day.optString("date"))) return day;
        }
        return null;
    }

    private static String value(JSONObject source, String key, String unit) {
        double number = source == null ? Double.NaN : source.optDouble(key, Double.NaN);
        if (!Double.isFinite(number) || ("%".equals(unit) && (number < 0 || number > 100))) return "—";
        return (number == Math.rint(number) ? Long.toString(Math.round(number)) : Double.toString(number)) + unit;
    }

    private static int icon(String icon) {
        switch (icon) {
            case "sun": return R.drawable.widget_ic_sun;
            case "partly": return R.drawable.widget_ic_partly;
            case "cloud": return R.drawable.widget_ic_cloud;
            case "rain": return R.drawable.widget_ic_rain;
            case "thunder": return R.drawable.widget_ic_thunder;
            case "fog": return R.drawable.widget_ic_fog;
            case "snow": return R.drawable.widget_ic_snow;
            default: return R.drawable.widget_ic_unknown;
        }
    }
}
