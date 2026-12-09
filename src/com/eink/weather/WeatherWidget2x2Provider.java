package com.eink.weather;

import android.appwidget.AppWidgetManager;
import android.content.Context;

public class WeatherWidget2x2Provider extends WeatherWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        render(context, manager, ids, R.layout.widget_2x2, R.id.w22_root, false);
    }
}
