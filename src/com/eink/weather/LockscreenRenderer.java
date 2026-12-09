package com.eink.weather;

import android.app.WallpaperManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.DisplayMetrics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.Locale;

public class LockscreenRenderer {
    private static final String TAG = "EinkWeather";
    private static final String FILE_NAME = "lockscreen_weather.png";

    public static synchronized String renderAndSetLockscreen(Context ctx, JSONObject data, boolean setWallpaper) throws Exception {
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
        JSONArray alerts = city == null ? null : WeatherAlerts.forCity(ctx, city).optJSONArray("items");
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

        // 1. Always write private fast-access copy
        File privateFile = new File(ctx.getExternalFilesDir(null), "lockscreen_weather.png");
        writeBitmapPng(bmp, privateFile);

        // 2. Write custom path if configured (fallback silently to private copy if unprivileged)
        File outFile = resolveOutputFile(ctx);
        String savedNote = "";
        if (!outFile.getAbsolutePath().equals(privateFile.getAbsolutePath())) {
            try {
                writeBitmapPng(bmp, outFile);
            } catch (Exception customErr) {
                android.util.Log.w(TAG, "Custom PNG write failed; using private copy", customErr);
                outFile = privateFile;
                savedNote = " (fallback)";
            }
        }

        // 3. Sync in-place to public Pictures/EinkWeather/lockscreen_weather.png
        saveToPublicPictures(ctx, bmp);

        if (setWallpaper) {
            WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK);
        }
        bmp.recycle();
        return outFile.getAbsolutePath() + savedNote;
    }

    private static void writeBitmapPng(Bitmap bmp, File target) throws Exception {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(target)) {
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                throw new java.io.IOException("PNG encoding failed");
            }
            fos.flush();
        }
    }

    private static void saveToPublicPictures(Context ctx, Bitmap bmp) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveToMediaStore(ctx, bmp);
            } else {
                File pubDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "EinkWeather");
                File pubFile = new File(pubDir, "lockscreen_weather.png");
                writeBitmapPng(bmp, pubFile);
                MediaScannerConnection.scanFile(ctx, new String[]{pubFile.getAbsolutePath()}, new String[]{"image/png"}, null);
                android.util.Log.i(TAG, "Public gallery saved (legacy): " + pubFile.getAbsolutePath());
            }
        } catch (Exception e) {
            android.util.Log.e(TAG, "Public gallery export failed; private copy retained", e);
        }
    }

    private static void saveToMediaStore(Context ctx, Bitmap bmp) throws Exception {
        ContentResolver resolver = ctx.getContentResolver();
        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String folder = Environment.DIRECTORY_PICTURES + "/EinkWeather/";
        String[] columns = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME};
        ArrayList<Uri> exact = new ArrayList<>();
        ArrayList<Uri> duplicates = new ArrayList<>();
        try (Cursor rows = resolver.query(collection, columns,
                MediaStore.MediaColumns.RELATIVE_PATH + " IN (?,?)",
                new String[]{folder, folder.substring(0, folder.length() - 1)}, null)) {
            if (rows == null) throw new java.io.IOException("MediaStore query returned null");
            while (rows.moveToNext()) {
                String name = rows.getString(1);
                Uri uri = android.content.ContentUris.withAppendedId(collection, rows.getLong(0));
                if (FILE_NAME.equals(name)) {
                    exact.add(uri);
                } else if (name != null && name.matches("lockscreen_weather ?\\([1-9][0-9]*\\)\\.png")
                        && ctx.getPackageName().equals(rows.getString(2))) {
                    duplicates.add(uri);
                }
            }
        }

        Uri saved = null;
        Exception updateError = null;
        for (Uri uri : exact) {
            try {
                setPending(resolver, uri, 1);
                writeMediaPng(resolver, uri, bmp);
                setPending(resolver, uri, 0);
                saved = uri;
                break;
            } catch (Exception e) {
                updateError = e;
                android.util.Log.w(TAG, "Public overwrite failed: " + uri, e);
            }
        }
        for (Uri uri : exact) {
            if (!uri.equals(saved)) deleteMediaRow(resolver, uri);
        }
        if (saved == null) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            saved = resolver.insert(collection, values);
            if (saved == null) throw new java.io.IOException("MediaStore insert returned null", updateError);
            try {
                try (Cursor row = resolver.query(saved, new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                        null, null, null)) {
                    if (row == null || !row.moveToFirst() || !FILE_NAME.equals(row.getString(0))) {
                        throw new java.io.IOException("MediaStore did not reserve the exact filename");
                    }
                }
                writeMediaPng(resolver, saved, bmp);
                setPending(resolver, saved, 0);
            } catch (Exception e) {
                try {
                    deleteMediaRow(resolver, saved);
                } catch (Exception cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
        }
        for (Uri uri : duplicates) deleteMediaRow(resolver, uri);
        android.util.Log.i(TAG, "Public gallery saved: " + saved);
    }

    private static void deleteMediaRow(ContentResolver resolver, Uri uri) throws java.io.IOException {
        if (resolver.delete(uri, null, null) != 1) {
            throw new java.io.IOException("MediaStore delete did not remove " + uri);
        }
    }

    private static void setPending(ContentResolver resolver, Uri uri, int pending) throws java.io.IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, pending);
        if (resolver.update(uri, values, null, null) != 1) {
            throw new java.io.IOException("MediaStore pending update failed: " + uri);
        }
    }

    private static void writeMediaPng(ContentResolver resolver, Uri uri, Bitmap bmp) throws java.io.IOException {
        try (OutputStream output = resolver.openOutputStream(uri, "wt")) {
            if (output == null || !bmp.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new java.io.IOException("MediaStore PNG write failed");
            }
            output.flush();
        }
    }

    public static File resolveOutputFile(Context ctx) {
        JSONObject cfg = WeatherRepository.getConfig(ctx);
        String custom = cfg.optString("lockscreenPath", "").trim();
        if (!custom.isEmpty()) {
            if (custom.toLowerCase(Locale.US).endsWith(".png")) {
                return new File(custom);
            }
            return new File(custom, "lockscreen_weather.png");
        }
        return new File(ctx.getExternalFilesDir(null), "lockscreen_weather.png");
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
