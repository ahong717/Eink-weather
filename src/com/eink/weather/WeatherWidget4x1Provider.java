package com.eink.weather;

import android.appwidget.AppWidgetManager;
import android.content.Context;

public class WeatherWidget4x1Provider extends WeatherWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        render(context, manager, ids, R.layout.widget_4x1, R.id.w41_root, false);
    }

    public static void updateAll(Context context) {
        update(context, new WeatherWidget4x1Provider());
    }
}
