package com.eink.weather;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private WebView webView;
    private android.widget.FrameLayout rootView;
    private android.widget.TextView brightnessHud;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private BroadcastReceiver unlockReceiver;
    private boolean brightCandidate = false;
    private boolean brightDragging = false;
    private float touchDownX = 0f;
    private float touchDownY = 0f;
    private int startBrightPct = 50;
    private int currentBrightPct = -1;
    private final Runnable hideHudRunnable = () -> {
        if (brightnessHud != null) brightnessHud.setVisibility(View.GONE);
    };

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVerticalScrollBarEnabled(true);
        webView.setHorizontalScrollBarEnabled(false);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setTextZoom(100);

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        rootView = new android.widget.FrameLayout(this);
        rootView.setBackgroundColor(Color.WHITE);
        rootView.addView(webView, new android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT
        ));

        float density = getResources().getDisplayMetrics().density;
        brightnessHud = new android.widget.TextView(this);
        brightnessHud.setTextColor(Color.BLACK);
        brightnessHud.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        brightnessHud.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        int padH = Math.round(16 * density);
        int padV = Math.round(10 * density);
        brightnessHud.setPadding(padH, padV, padH, padV);
        android.graphics.drawable.GradientDrawable hudBg = new android.graphics.drawable.GradientDrawable();
        hudBg.setColor(Color.WHITE);
        hudBg.setCornerRadius(4 * density);
        hudBg.setStroke(Math.max(2, Math.round(2 * density)), Color.BLACK);
        brightnessHud.setBackground(hudBg);
        brightnessHud.setVisibility(View.GONE);
        android.widget.FrameLayout.LayoutParams hudLp = new android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.CENTER
        );
        rootView.addView(brightnessHud, hudLp);

        setContentView(rootView);

        android.content.SharedPreferences prefs = getSharedPreferences("eink_weather_prefs", MODE_PRIVATE);
        int savedBright = prefs.getInt("brightness_pct", -1);
        if (savedBright >= 0 && savedBright <= 100) {
            currentBrightPct = savedBright;
            android.view.WindowManager.LayoutParams wlp = getWindow().getAttributes();
            wlp.screenBrightness = savedBright / 100f;
            getWindow().setAttributes(wlp);
        }

        rootView.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sysBars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom);
            } else {
                v.setPadding(
                    insets.getSystemWindowInsetLeft(),
                    insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),
                    insets.getSystemWindowInsetBottom()
                );
            }
            return insets;
        });

        Window window = getWindow();
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setStatusBarColor(Color.WHITE);
        window.setNavigationBarColor(Color.WHITE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            );
        }

        webView.loadUrl("file:///android_asset/index.html");

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1002);
            }
        }

        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_USER_PRESENT.equals(intent.getAction()) && webView != null) {
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onAppUnlock && window.__onAppUnlock()", null
                    ));
                }
            }
        };
        registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_PRESENT));
    }

    private int readCurrentBrightnessPct() {
        if (currentBrightPct >= 0 && currentBrightPct <= 100) {
            return currentBrightPct;
        }
        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (lp.screenBrightness >= 0f) {
            return Math.max(0, Math.min(100, Math.round(lp.screenBrightness * 100f)));
        }
        try {
            int sys = android.provider.Settings.System.getInt(
                getContentResolver(), android.provider.Settings.System.SCREEN_BRIGHTNESS, 128
            );
            return Math.max(0, Math.min(100, Math.round((sys / 255f) * 100f)));
        } catch (Exception e) {
            return 50;
        }
    }

    private void applyBrightnessPct(int pct) {
        int clamped = Math.max(0, Math.min(100, pct));
        currentBrightPct = clamped;
        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = clamped / 100f;
        getWindow().setAttributes(lp);
        getSharedPreferences("eink_weather_prefs", MODE_PRIVATE)
            .edit().putInt("brightness_pct", clamped).apply();
        if (brightnessHud != null) {
            brightnessHud.removeCallbacks(hideHudRunnable);
            brightnessHud.setText("☀ 亮度 " + clamped + "%");
            brightnessHud.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (rootView != null && rootView.getWidth() > 0 && rootView.getHeight() > 0) {
            float density = getResources().getDisplayMetrics().density;
            float edgeZonePx = 42f * density;
            float slopPx = 12f * density;
            int rightBound = rootView.getWidth() - rootView.getPaddingRight();
            int action = ev.getActionMasked();

            if (action == android.view.MotionEvent.ACTION_DOWN) {
                float x = ev.getX();
                brightDragging = false;
                if (x >= rightBound - edgeZonePx && x <= rightBound + 4f * density) {
                    brightCandidate = true;
                    touchDownX = x;
                    touchDownY = ev.getY();
                    startBrightPct = readCurrentBrightnessPct();
                } else {
                    brightCandidate = false;
                }
            } else if (action == android.view.MotionEvent.ACTION_MOVE && brightCandidate) {
                float dx = ev.getX() - touchDownX;
                float dy = ev.getY() - touchDownY;
                if (!brightDragging) {
                    if (Math.abs(dy) > slopPx && Math.abs(dy) > Math.abs(dx) * 1.4f) {
                        brightDragging = true;
                        android.view.MotionEvent cancelEv = android.view.MotionEvent.obtain(ev);
                        cancelEv.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancelEv);
                        cancelEv.recycle();
                    } else if (Math.abs(dx) > slopPx * 1.3f) {
                        brightCandidate = false;
                    }
                }
                if (brightDragging) {
                    int usableH = Math.max(200, rootView.getHeight() - rootView.getPaddingTop() - rootView.getPaddingBottom());
                    int deltaPct = Math.round((-dy / (usableH * 0.65f)) * 100f);
                    applyBrightnessPct(startBrightPct + deltaPct);
                    return true;
                }
            } else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                boolean wasDragging = brightDragging;
                brightCandidate = false;
                brightDragging = false;
                if (wasDragging) {
                    if (brightnessHud != null) {
                        brightnessHud.postDelayed(hideHudRunnable, 600);
                    }
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.post(() -> webView.evaluateJavascript(
                "window.__onAppResume && window.__onAppResume()", null
            ));
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript(
                "(function(){ return window.__handleBack ? window.__handleBack() : false; })()",
                value -> {
                    if (!"true".equals(value)) {
                        moveTaskToBack(true);
                    }
                }
            );
        } else {
            moveTaskToBack(true);
        }
    }

    @Override
    protected void onDestroy() {
        if (unlockReceiver != null) {
            try { unregisterReceiver(unlockReceiver); } catch (Exception ignored) {}
        }
        executor.shutdownNow();
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void httpGet(final String reqId, final String urlStr) {
            executor.execute(() -> {
                HttpURLConnection conn = null;
                boolean ok = false;
                int status = 0;
                String body = "";
                try {
                    URL url = new URL(urlStr);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(15000);
                    conn.setRequestProperty("User-Agent", "EinkWeather/1.0");
                    conn.setRequestProperty("Accept", "application/json");

                    status = conn.getResponseCode();
                    InputStream is = (status >= 200 && status < 400)
                        ? conn.getInputStream()
                        : conn.getErrorStream();
                    if (is != null) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                        StringBuilder sb = new StringBuilder();
                        char[] buf = new char[4096];
                        int n;
                        while ((n = br.read(buf)) != -1) {
                            sb.append(buf, 0, n);
                        }
                        br.close();
                        body = sb.toString();
                    }
                    ok = (status >= 200 && status < 300);
                } catch (Exception e) {
                    body = e.getClass().getSimpleName() + ": " + e.getMessage();
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
                final boolean finalOk = ok;
                final int finalStatus = status;
                final String quotedReqId = JSONObject.quote(reqId);
                final String quotedBody = JSONObject.quote(body);
                if (webView != null) {
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onNativeHttp && window.__onNativeHttp(" +
                        quotedReqId + "," + finalOk + "," + finalStatus + "," + quotedBody + ")",
                        null
                    ));
                }
            });
        }

        @JavascriptInterface
        public String readCwaKeyFile() {
            try {
                File dir = getExternalFilesDir(null);
                if (dir == null) return "";
                File f = new File(dir, "cwa_api_key.txt");
                if (!f.exists() || !f.isFile()) return "";
                BufferedReader br = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)
                );
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                        br.close();
                        return trimmed;
                    }
                }
                br.close();
            } catch (Exception ignored) {
            }
            return "";
        }

        @JavascriptInterface
        public String getCwaKeyFilePath() {
            File dir = getExternalFilesDir(null);
            return dir != null ? new File(dir, "cwa_api_key.txt").getAbsolutePath() : "";
        }

        @JavascriptInterface
        public void setKeepScreenOn(final boolean keepOn) {
            runOnUiThread(() -> {
                if (keepOn) {
                    getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } else {
                    getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }

        @JavascriptInterface
        public void setScreenOrientation(final String mode) {
            runOnUiThread(() -> {
                if ("portrait".equals(mode)) {
                    setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                } else if ("landscape".equals(mode)) {
                    setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                } else {
                    setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                }
            });
        }

        @JavascriptInterface
        public boolean isIgnoringBatteryOptimizations() {
            try {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        @SuppressLint("BatteryLife")
        public void requestIgnoreBatteryOptimizations() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    i.setData(android.net.Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void setKeepAliveService(final boolean enable) {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(MainActivity.this, KeepAliveService.class);
                    if (enable) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(intent);
                        } else {
                            startService(intent);
                        }
                    } else {
                        stopService(intent);
                    }
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void exportLockscreen(final boolean setAsLockWallpaper, final boolean silent) {
            runOnUiThread(() -> {
                try {
                    if (webView == null || webView.getWidth() <= 0 || webView.getHeight() <= 0) {
                        notifyLockscreenResult(false, "畫面尚未就緒", silent);
                        return;
                    }
                    int w = webView.getWidth();
                    int h = webView.getHeight();
                    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(bmp);
                    canvas.drawColor(Color.WHITE);
                    webView.draw(canvas);

                    executor.execute(() -> {
                        try {
                            File dir = getExternalFilesDir(null);
                            File outFile = new File(dir, "lockscreen_weather.png");
                            java.io.FileOutputStream fos = new java.io.FileOutputStream(outFile);
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                            fos.flush();
                            fos.close();

                            if (setAsLockWallpaper) {
                                WallpaperManager wm = WallpaperManager.getInstance(MainActivity.this);
                                wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK);
                            }
                            bmp.recycle();
                            notifyLockscreenResult(true, outFile.getAbsolutePath(), silent);
                        } catch (Exception e) {
                            bmp.recycle();
                            notifyLockscreenResult(false, e.getMessage(), silent);
                        }
                    });
                } catch (Exception e) {
                    notifyLockscreenResult(false, e.getMessage(), silent);
                }
            });
        }

        @JavascriptInterface
        public String getAppVersionName() {
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                return pi.versionName != null ? pi.versionName : "1.1.0";
            } catch (Exception e) {
                return "1.1.0";
            }
        }

        @JavascriptInterface
        public int getAppVersionCode() {
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    return (int) pi.getLongVersionCode();
                }
                return pi.versionCode;
            } catch (Exception e) {
                return 2;
            }
        }

        @JavascriptInterface
        public void downloadAndInstallApk(final String apkUrl) {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
                    notifyApkUpdateStatus("perm", "請先開啟「允許安裝未知應用程式」權限，返回後再點一次安裝");
                    try {
                        Intent permIntent = new Intent(
                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            android.net.Uri.parse("package:" + getPackageName())
                        );
                        startActivity(permIntent);
                    } catch (Exception ignored) {}
                    return;
                }
                notifyApkUpdateStatus("downloading", "正在下載更新 APK...");
                executor.execute(() -> {
                    HttpURLConnection conn = null;
                    try {
                        String curUrl = apkUrl;
                        for (int hop = 0; hop < 6; hop++) {
                            conn = (HttpURLConnection) new URL(curUrl).openConnection();
                            conn.setInstanceFollowRedirects(false);
                            conn.setRequestMethod("GET");
                            conn.setConnectTimeout(20000);
                            conn.setReadTimeout(30000);
                            conn.setRequestProperty("User-Agent", "EinkWeather-Updater/1.1");
                            int code = conn.getResponseCode();
                            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                                String loc = conn.getHeaderField("Location");
                                conn.disconnect();
                                if (loc == null || loc.isEmpty()) throw new Exception("重新導向網址為空");
                                curUrl = new URL(new URL(curUrl), loc).toString();
                                continue;
                            }
                            if (code < 200 || code >= 300) {
                                throw new Exception("HTTP " + code);
                            }
                            break;
                        }
                        if (conn == null) throw new Exception("連線失敗");
                        int total = conn.getContentLength();
                        File cacheDir = getExternalCacheDir();
                        if (cacheDir == null) cacheDir = getCacheDir();
                        File outApk = new File(cacheDir, "update.apk");
                        InputStream is = conn.getInputStream();
                        java.io.FileOutputStream fos = new java.io.FileOutputStream(outApk);
                        byte[] buf = new byte[8192];
                        int n;
                        long readBytes = 0;
                        int lastPct = -1;
                        while ((n = is.read(buf)) != -1) {
                            fos.write(buf, 0, n);
                            readBytes += n;
                            if (total > 0) {
                                int pct = (int) ((readBytes * 100L) / total);
                                if (pct != lastPct && pct % 10 == 0) {
                                    lastPct = pct;
                                    notifyApkUpdateStatus("downloading", "正在下載更新 APK... " + pct + "%");
                                }
                            }
                        }
                        fos.flush();
                        fos.close();
                        is.close();
                        if (outApk.length() < 10000) {
                            throw new Exception("下載檔案過小，可能非有效 APK");
                        }
                        FileInputStream fis = new FileInputStream(outApk);
                        int b0 = fis.read();
                        int b1 = fis.read();
                        fis.close();
                        if (b0 != 0x50 || b1 != 0x4B) {
                            throw new Exception("檔案格式驗證失敗（非 APK 封裝）");
                        }
                        notifyApkUpdateStatus("installing", "下載完成（" + (outApk.length() / 1024) + " KB），正在啟動系統安裝器...");
                        runOnUiThread(() -> {
                            try {
                                android.net.Uri uri = android.net.Uri.parse("content://com.eink.weather.apkprovider/update.apk");
                                Intent install = new Intent(Intent.ACTION_VIEW);
                                install.setDataAndType(uri, "application/vnd.android.package-archive");
                                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(install);
                            } catch (Exception e) {
                                notifyApkUpdateStatus("error", "啟動安裝器失敗：" + e.getMessage());
                            }
                        });
                    } catch (Exception e) {
                        notifyApkUpdateStatus("error", "下載更新失敗：" + e.getMessage());
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                });
            });
        }

        private void notifyApkUpdateStatus(final String state, final String msg) {
            if (webView != null) {
                final String qState = JSONObject.quote(state != null ? state : "");
                final String qMsg = JSONObject.quote(msg != null ? msg : "");
                webView.post(() -> webView.evaluateJavascript(
                    "window.__onApkUpdateStatus && window.__onApkUpdateStatus(" + qState + "," + qMsg + ")",
                    null
                ));
            }
        }

        private void notifyLockscreenResult(final boolean ok, final String msg, final boolean silent) {
            if (webView != null) {
                final String qMsg = JSONObject.quote(msg != null ? msg : "");
                webView.post(() -> webView.evaluateJavascript(
                    "window.__onLockscreenExported && window.__onLockscreenExported(" + ok + "," + qMsg + "," + silent + ")",
                    null
                ));
            }
        }
    }

    public static class KeepAliveService extends android.app.Service {
        private static final String CHANNEL_ID = "eink_weather_keepalive_v2";
        private static final int NOTIF_ID = 1001;

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                    android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        CHANNEL_ID, "背景保活服務", android.app.NotificationManager.IMPORTANCE_LOW
                    );
                    ch.setShowBadge(false);
                    ch.setSound(null, null);
                    ch.enableVibration(false);
                    nm.createNotificationChannel(ch);
                }
            }
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class),
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    ? android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE
                    : android.app.PendingIntent.FLAG_UPDATE_CURRENT
            );
            android.app.Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new android.app.Notification.Builder(this, CHANNEL_ID)
                : new android.app.Notification.Builder(this);
            android.app.Notification notif = builder
                .setContentTitle("E-Ink 天氣運作中")
                .setContentText("維持背景常駐與天氣更新")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, notif);
            }
            return START_STICKY;
        }

        @Override
        public android.os.IBinder onBind(Intent intent) {
            return null;
        }
    }

    public static class ApkFileProvider extends android.content.ContentProvider {
        @Override
        public boolean onCreate() {
            return true;
        }

        private File getApkFile() {
            Context ctx = getContext();
            if (ctx == null) return null;
            File dir = ctx.getExternalCacheDir();
            if (dir == null) dir = ctx.getCacheDir();
            return new File(dir, "update.apk");
        }

        @Override
        public android.database.Cursor query(android.net.Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            File f = getApkFile();
            String[] cols = projection != null ? projection : new String[]{
                android.provider.OpenableColumns.DISPLAY_NAME,
                android.provider.OpenableColumns.SIZE
            };
            android.database.MatrixCursor cursor = new android.database.MatrixCursor(cols, 1);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (android.provider.OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                    row[i] = "EinkWeather.apk";
                } else if (android.provider.OpenableColumns.SIZE.equals(cols[i])) {
                    row[i] = (f != null && f.exists()) ? f.length() : 0L;
                }
            }
            cursor.addRow(row);
            return cursor;
        }

        @Override
        public String getType(android.net.Uri uri) {
            return "application/vnd.android.package-archive";
        }

        @Override
        public android.os.ParcelFileDescriptor openFile(android.net.Uri uri, String mode) throws java.io.FileNotFoundException {
            File f = getApkFile();
            if (f == null || !f.exists()) {
                throw new java.io.FileNotFoundException("update.apk not found");
            }
            return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }

        @Override
        public android.net.Uri insert(android.net.Uri uri, android.content.ContentValues values) { return null; }

        @Override
        public int delete(android.net.Uri uri, String selection, String[] selectionArgs) { return 0; }

        @Override
        public int update(android.net.Uri uri, android.content.ContentValues values, String selection, String[] selectionArgs) { return 0; }
    }
}
