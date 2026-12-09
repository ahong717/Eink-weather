package com.eink.weather;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.DisplayMetrics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class LockscreenRenderer {

    public static String renderAndSetLockscreen(Context ctx, JSONObject data, boolean setWallpaper) throws Exception {
        if (data == null) throw new Exception("尚無天氣資料");
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int w = dm.widthPixels > 0 ? dm.widthPixels : 720;
        int h = dm.heightPixels > 0 ? dm.heightPixels : 1440;

        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.WHITE);

        float sx = w / 720f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);

        int padX = Math.round(36 * sx);
        int y = Math.round(96 * sx);

        JSONObject city = data.optJSONObject("city");
        String cityName = city != null ? city.optString("name", "台北市 大安區") : "台北市 大安區";
        JSONObject cur = data.optJSONObject("current");
        if (cur == null) cur = new JSONObject();

        // City Title
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(46 * sx);
        c.drawText(cityName, padX, y, p);
        y += Math.round(36 * sx);

        // Source & Time
        SimpleDateFormat hmFmt = new SimpleDateFormat("MM/dd HH:mm", Locale.US);
        String updStr = hmFmt.format(new Date(data.optLong("updatedAt", System.currentTimeMillis())));
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(22 * sx);
        c.drawText("來源：" + data.optString("sourceName", "Open-Meteo") + " · 更新 " + updStr, padX, y, p);
        y += Math.round(28 * sx);

        // Divider
        p.setStrokeWidth(3 * sx);
        c.drawLine(padX, y, w - padX, y, p);
        y += Math.round(110 * sx);

        // Big Temp & Condition
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(116 * sx);
        c.drawText(cur.optString("temp", "—") + "°", padX, y, p);

        p.setTextAlign(Paint.Align.RIGHT);
        p.setTextSize(36 * sx);
        c.drawText(cur.optString("cond", "—"), w - padX, y - Math.round(38 * sx), p);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(26 * sx);
        c.drawText("體感 " + cur.optString("feels", "—") + "° · 降雨 " + cur.optString("pop", "—") + "%", w - padX, y, p);
        p.setTextAlign(Paint.Align.LEFT);
        y += Math.round(40 * sx);

        // Alerts if present
        JSONArray alerts = data.optJSONArray("alerts");
        if (alerts != null && alerts.length() > 0) {
            RectF ab = new RectF(padX, y, w - padX, y + Math.round(68 * sx));
            p.setStyle(Paint.Style.FILL);
            c.drawRect(ab, p);
            p.setColor(Color.WHITE);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(24 * sx);
            c.drawText("▲ " + alerts.optJSONObject(0).optString("title", "天氣警報"), padX + 16 * sx, y + 42 * sx, p);
            p.setColor(Color.BLACK);
            y += Math.round(86 * sx);
        }

        // Hourly 6-col summary
        JSONArray hourly = data.optJSONArray("futureHourly");
        if (hourly != null && hourly.length() > 0) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * sx);
            int boxH = Math.round(180 * sx);
            c.drawRect(padX, y, w - padX, y + boxH, p);
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(24 * sx);
            c.drawText("逐時預報", padX + 16 * sx, y + 34 * sx, p);
            c.drawLine(padX, y + 48 * sx, w - padX, y + 48 * sx, p);

            int count = Math.min(6, hourly.length());
            float colW = (w - padX * 2f) / count;
            p.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < count; i++) {
                JSONObject hItem = hourly.optJSONObject(i);
                float cx = padX + colW * i + colW / 2f;
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(22 * sx);
                c.drawText(hItem.optString("time", "--"), cx, y + 84 * sx, p);
                p.setTextSize(32 * sx);
                c.drawText(hItem.optString("temp", "—") + "°", cx, y + 128 * sx, p);
                p.setTextSize(21 * sx);
                c.drawText(hItem.optString("pop", "—") + "%", cx, y + 162 * sx, p);
            }
            p.setTextAlign(Paint.Align.LEFT);
            y += boxH + Math.round(24 * sx);
        }

        // Daily 3-day summary
        JSONArray daily = data.optJSONArray("daily");
        if (daily != null && daily.length() > 0) {
            int dCount = Math.min(4, daily.length());
            int boxH = Math.round((64 + dCount * 54) * sx);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * sx);
            c.drawRect(padX, y, w - padX, y + boxH, p);
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(24 * sx);
            c.drawText("未來預報", padX + 16 * sx, y + 34 * sx, p);
            c.drawLine(padX, y + 48 * sx, w - padX, y + 48 * sx, p);

            int gMin = 99, gMax = -99;
            for (int i = 0; i < dCount; i++) {
                JSONObject d = daily.optJSONObject(i);
                gMin = Math.min(gMin, d.optInt("min", 20));
                gMax = Math.max(gMax, d.optInt("max", 25));
            }
            int span = Math.max(1, gMax - gMin);

            for (int i = 0; i < dCount; i++) {
                JSONObject d = daily.optJSONObject(i);
                float ry = y + (88 + i * 52) * sx;
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(24 * sx);
                String dt = d.optString("date", "");
                String lbl = i == 0 ? "今天 " + (dt.length() >= 10 ? dt.substring(5).replace('-', '/') : dt)
                    : (dt.length() >= 10 ? dt.substring(5).replace('-', '/') : dt);
                c.drawText(lbl, padX + 16 * sx, ry, p);
                c.drawText(d.optString("pop", "—") + "%", padX + 185 * sx, ry, p);
                c.drawText(d.optInt("min", 20) + "°", padX + 260 * sx, ry, p);

                float barL = padX + 325 * sx;
                float barR = w - padX - 85 * sx;
                float barW = barR - barL;
                p.setStyle(Paint.Style.STROKE);
                c.drawRect(barL, ry - 16 * sx, barR, ry - 2 * sx, p);
                p.setStyle(Paint.Style.FILL);
                float fL = barL + ((d.optInt("min", 20) - gMin) / (float) span) * barW;
                float fW = Math.max(10 * sx, ((d.optInt("max", 25) - d.optInt("min", 20)) / (float) span) * barW);
                c.drawRect(fL, ry - 16 * sx, Math.min(barR, fL + fW), ry - 2 * sx, p);

                p.setTextAlign(Paint.Align.RIGHT);
                c.drawText(d.optInt("max", 25) + "°", w - padX - 16 * sx, ry, p);
                p.setTextAlign(Paint.Align.LEFT);
            }
            y += boxH + Math.round(24 * sx);
        }

        // Metrics 2x2
        int mBoxH = Math.round(180 * sx);
        if (y + mBoxH < h - 40 * sx) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * sx);
            c.drawRect(padX, y, w - padX, y + mBoxH, p);
            float midX = w / 2f;
            float midY = y + mBoxH / 2f;
            c.drawLine(midX, y, midX, y + mBoxH, p);
            c.drawLine(padX, midY, w - padX, midY, p);

            p.setStyle(Paint.Style.FILL);
            drawMetricCell(c, p, padX + 16 * sx, y + 32 * sx, "空氣品質 (AQI)", cur.optString("aqi", "—") + " " + cur.optString("aqiLabel", ""), sx);
            drawMetricCell(c, p, midX + 16 * sx, y + 32 * sx, "紫外線 (UV)", cur.optString("uv", "—") + " " + cur.optString("uvLabel", ""), sx);
            drawMetricCell(c, p, padX + 16 * sx, midY + 32 * sx, "濕度 / 露點", cur.optString("humidity", "—") + "% · 露點 " + cur.optString("dewPoint", "—") + "°", sx);
            drawMetricCell(c, p, midX + 16 * sx, midY + 32 * sx, "風向 / 風速", cur.optString("windDir", "—") + " " + cur.optString("windSpeed", "—") + " m/s", sx);
        }

        File dir = ctx.getExternalFilesDir(null);
        File outFile = new File(dir, "lockscreen_weather.png");
        FileOutputStream fos = new FileOutputStream(outFile);
        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        fos.flush();
        fos.close();

        if (setWallpaper) {
            WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK);
        }
        bmp.recycle();
        return outFile.getAbsolutePath();
    }

    private static void drawMetricCell(Canvas c, Paint p, float x, float y, String label, String val, float sx) {
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(20 * sx);
        c.drawText(label, x, y, p);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(26 * sx);
        c.drawText(val.trim(), x, y + 36 * sx, p);
    }
}
