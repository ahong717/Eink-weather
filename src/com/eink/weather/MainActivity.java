package com.eink.weather;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQ_LOC = 101;
    private static final int REQ_GALLERY_WRITE = 102;
    private WebView webView;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private BroadcastReceiver unlockReceiver;
    private ConnectivityManager.NetworkCallback networkCallback;

    private FrameLayout rootLayout;
    private boolean dashboardNavigationVisible = true;
    private volatile boolean resumed;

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

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.WHITE);
        rootLayout.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        setContentView(rootLayout);

        rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sysBars = insets.getInsets(WindowInsets.Type.systemBars());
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

        applyDisplayMode(WeatherRepository.getConfig(this));
        WeatherJobService.schedule(this);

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

        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                networkCallback = new ConnectivityManager.NetworkCallback() {
                    private boolean wasValidated = false;

                    private void notifyIfValidated(NetworkCapabilities caps) {
                        boolean validated = caps != null
                            && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                            && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                        if (validated && !wasValidated && webView != null) {
                            webView.post(() -> webView.evaluateJavascript(
                                "window.__onNetworkAvailable && window.__onNetworkAvailable()", null
                            ));
                        }
                        wasValidated = validated;
                    }

                    @Override
                    public void onAvailable(Network network) {
                        notifyIfValidated(cm.getNetworkCapabilities(network));
                    }

                    @Override
                    public void onCapabilitiesChanged(Network network, NetworkCapabilities networkCapabilities) {
                        notifyIfValidated(networkCapabilities);
                    }

                    @Override
                    public void onLost(Network network) {
                        wasValidated = false;
                    }
                };
                cm.registerDefaultNetworkCallback(networkCallback);
            }
        } catch (Exception ignored) {}

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void applyDisplayMode(JSONObject cfg) {
        final boolean signage = "signage".equals(cfg.optString("mode", "standby"));
        final boolean dark = cfg.optBoolean("darkMode", false);
        runOnUiThread(() -> {
            Window window = getWindow();
            if (signage) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
            int bg = dark ? Color.BLACK : Color.WHITE;
            if (rootLayout != null) rootLayout.setBackgroundColor(bg);
            if (webView != null) webView.setBackgroundColor(bg);
            window.setStatusBarColor(bg);
            window.setNavigationBarColor(bg);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                               WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    controller.setSystemBarsAppearance(dark ? 0 : mask, mask);
                }
            } else {
                window.getDecorView().setSystemUiVisibility(
                    dark ? 0 : (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                );
            }
            applyDashboardNavigation();
        });
    }

    private void applyDashboardNavigation() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller == null) return;
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (dashboardNavigationVisible) {
                controller.show(WindowInsets.Type.navigationBars());
            } else {
                controller.hide(WindowInsets.Type.navigationBars());
            }
        } else {
            View decor = window.getDecorView();
            int hideNavigation = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(dashboardNavigationVisible ? flags & ~hideNavigation : flags | hideNavigation);
        }
        if (rootLayout != null) rootLayout.requestApplyInsets();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyDashboardNavigation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (webView != null) {
            webView.post(() -> webView.evaluateJavascript(
                "window.__onAppResume && window.__onAppResume()", null
            ));
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    private boolean canCheckAlerts() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        return resumed && power != null && power.isInteractive()
            && (keyguard == null || !keyguard.isKeyguardLocked());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_GALLERY_WRITE) {
            new AndroidBridge().syncLockscreenFromCache();
            return;
        }
        if (requestCode == REQ_LOC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                runLocateFlow();
            } else if (webView != null) {
                final String qErr = JSONObject.quote("未授予位置權限，無法自動定位");
                webView.post(() -> webView.evaluateJavascript(
                    "window.__onLocatedCity && window.__onLocatedCity(false, null, " + qErr + ")", null
                ));
            }
        }
    }

    private void runLocateFlow() {
        LocationHelper.locateCurrentCity(this, (ok, cityObj, err) -> {
            if (webView != null) {
                final String cJson = cityObj != null ? cityObj.toString() : "null";
                final String qErr = JSONObject.quote(err != null ? err : "");
                webView.post(() -> webView.evaluateJavascript(
                    "window.__onLocatedCity && window.__onLocatedCity(" + ok + "," + cJson + "," + qErr + ")", null
                ));
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript(
                "(function(){ return window.__handleBack ? window.__handleBack() : false; })()",
                value -> {
                    if (!"true".equals(value)) {
                        MainActivity.super.onBackPressed();
                    }
                }
            );
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (unlockReceiver != null) {
            try { unregisterReceiver(unlockReceiver); } catch (Exception ignored) {}
        }
        if (networkCallback != null) {
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {}
        }
        executor.shutdownNow();
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void setDashboardNavigationVisible(boolean visible) {
            runOnUiThread(() -> {
                if (dashboardNavigationVisible == visible) return;
                dashboardNavigationVisible = visible;
                applyDashboardNavigation();
            });
        }

        @JavascriptInterface
        public String getConfigJson() {
            return WeatherRepository.getConfig(MainActivity.this).toString();
        }

        @JavascriptInterface
        public void saveConfigJson(String json) {
            try {
                JSONObject cfg = new JSONObject(json);
                WeatherRepository.saveConfig(MainActivity.this, cfg);
                applyDisplayMode(cfg);
                WeatherJobService.schedule(MainActivity.this);
                WeatherWidgetProvider.updateAllWidgets(MainActivity.this);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String getCachedWeatherJson() {
            JSONObject cfg = WeatherRepository.getConfig(MainActivity.this);
            JSONObject data = WeatherRepository.getCachedWeather(
                MainActivity.this, WeatherRepository.getActiveCacheKey(cfg)
            );
            return data != null ? data.toString() : "null";
        }

        @JavascriptInterface
        public String getWeatherAlertsJson() {
            JSONObject config = WeatherRepository.getConfig(MainActivity.this);
            return WeatherAlerts.forCity(MainActivity.this, WeatherRepository.getActiveCity(config)).toString();
        }

        @JavascriptInterface
        public void refreshWeatherAlerts() {
            if (!canCheckAlerts() || !WeatherAlerts.beginRefresh()) return;
            executor.execute(() -> {
                WeatherAlerts.refresh(MainActivity.this::canCheckAlerts);
                if (resumed && webView != null) {
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onWeatherAlertsChanged && window.__onWeatherAlertsChanged()", null
                    ));
                }
            });
        }

        @JavascriptInterface
        public int getCacheCount() {
            return WeatherRepository.getAllCache(MainActivity.this).length();
        }

        @JavascriptInterface
        public void clearCache() {
            WeatherRepository.clearCache(MainActivity.this);
        }

        @JavascriptInterface
        public boolean isCacheStale(boolean halfThreshold) {
            return WeatherRepository.isCacheStale(MainActivity.this, halfThreshold);
        }

        @JavascriptInterface
        public int getRemainingCooldownMinutes() {
            return WeatherRepository.getRemainingCooldownMinutes(MainActivity.this);
        }

        @JavascriptInterface
        public void fetchWeatherAsync() {
            JSONObject requestedConfig = WeatherRepository.getConfig(MainActivity.this);
            String requestedKey = WeatherRepository.getActiveCacheKey(requestedConfig);
            executor.execute(() -> {
                WeatherRepository.FetchResult res = WeatherRepository.fetchAndCache(MainActivity.this, requestedConfig);
                if (!requestedKey.equals(WeatherRepository.getActiveCacheKey(
                        WeatherRepository.getConfig(MainActivity.this)))) return;
                if (webView != null) {
                    final String dataJson = res.data != null ? res.data.toString() : "null";
                    final String qErr = JSONObject.quote(res.error != null ? res.error : "");
                    final String qKey = JSONObject.quote(requestedKey);
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onWeatherFetched && window.__onWeatherFetched(" +
                        res.ok + "," + dataJson + "," + qErr + "," + qKey + ")", null
                    ));
                }
                WeatherWidgetProvider.updateAllWidgets(MainActivity.this);
                if (res.ok && res.data != null) {
                    JSONObject cfg = WeatherRepository.getConfig(MainActivity.this);
                    if (cfg.optBoolean("autoLockscreen", false)) {
                        try {
                            LockscreenRenderer.renderAndSetLockscreen(MainActivity.this, res.data, true);
                        } catch (Exception ignored) {}
                    }
                }
            });
        }

        @JavascriptInterface
        public String getLockscreenPath() {
            return LockscreenRenderer.resolveOutputFile(MainActivity.this).getAbsolutePath();
        }

        @JavascriptInterface
        public String getDefaultLockscreenPath() {
            return new java.io.File(getExternalFilesDir(null), "lockscreen_weather.png").getAbsolutePath();
        }

        @JavascriptInterface
        public void copyText(String text) {
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("EinkWeather", text));
                }
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void syncLockscreenNow() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT <= 28
                        && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_GALLERY_WRITE);
                } else {
                    syncLockscreenFromCache();
                }
            });
        }

        private void syncLockscreenFromCache() {
            executor.execute(() -> {
                try {
                    JSONObject cfg = WeatherRepository.getConfig(MainActivity.this);
                    JSONObject data = WeatherRepository.getCachedWeather(
                        MainActivity.this, WeatherRepository.getActiveCacheKey(cfg)
                    );
                    if (data == null) {
                        WeatherRepository.FetchResult res = WeatherRepository.fetchAndCache(MainActivity.this);
                        data = res.data;
                    }
                    String path = LockscreenRenderer.renderAndSetLockscreen(MainActivity.this, data, true);
                    final String qMsg = JSONObject.quote(path);
                    if (webView != null) {
                        webView.post(() -> webView.evaluateJavascript(
                            "window.__onLockscreenSynced && window.__onLockscreenSynced(true," + qMsg + ")", null
                        ));
                    }
                } catch (Exception e) {
                    final String qMsg = JSONObject.quote(e.getMessage() != null ? e.getMessage() : "失敗");
                    if (webView != null) {
                        webView.post(() -> webView.evaluateJavascript(
                            "window.__onLockscreenSynced && window.__onLockscreenSynced(false," + qMsg + ")", null
                        ));
                    }
                }
            });
        }

        @JavascriptInterface
        public void locateCurrentCity() {
            runOnUiThread(() -> {
                if (!LocationHelper.hasPermission(MainActivity.this)) {
                    requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
                } else {
                    runLocateFlow();
                }
            });
        }

        @JavascriptInterface
        public void locateByIpOnly() {
            LocationHelper.locateByIp(MainActivity.this, (ok, cityObj, note) -> {
                if (webView != null) {
                    final String cJson = cityObj != null ? cityObj.toString() : "null";
                    final String qMsg = JSONObject.quote(note != null ? note : "");
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onLocatedCity && window.__onLocatedCity(" + ok + "," + cJson + "," + qMsg + ")", null
                    ));
                }
            });
        }

        @JavascriptInterface
        public void openLocationSettings() {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String readCwaKeyFile() {
            return WeatherRepository.readCwaKeyFile(MainActivity.this);
        }

        @JavascriptInterface
        public String readMoenvKeyFile() {
            return WeatherRepository.readMoenvKeyFile(MainActivity.this);
        }

        @JavascriptInterface
        public String getCwaKeyFilePath() {
            return WeatherRepository.getCwaKeyFilePath(MainActivity.this);
        }

        @JavascriptInterface
        public String getTownshipsJson() {
            return WeatherRepository.loadTownshipsJson(MainActivity.this).toString();
        }

        @JavascriptInterface
        public void openExternalUrl(String url) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                startActivity(i);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void httpGet(final String reqId, final String urlStr) {
            executor.execute(() -> {
                boolean ok = false;
                String body = "";
                try {
                    body = WeatherRepository.httpGet(urlStr, null);
                    ok = true;
                } catch (Exception e) {
                    body = e.getMessage() != null ? e.getMessage() : "Error";
                }
                final boolean fOk = ok;
                final String qId = JSONObject.quote(reqId);
                final String qBody = JSONObject.quote(body);
                if (webView != null) {
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onNativeHttp && window.__onNativeHttp(" + qId + "," + fOk + "," + qBody + ")", null
                    ));
                }
            });
        }

        @JavascriptInterface
        public String getAppVersion() {
            try {
                return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception e) {
                return "1.2.0";
            }
        }

        @JavascriptInterface
        public String getSystemLanguage() {
            String lang = java.util.Locale.getDefault().getLanguage();
            return (lang != null && lang.toLowerCase(java.util.Locale.ROOT).startsWith("zh")) ? "zh" : "en";
        }

        @JavascriptInterface
        public void checkGithubUpdateAsync() {
            executor.execute(() -> {
                org.json.JSONObject out = new org.json.JSONObject();
                try {
                    String curVer = getAppVersion();
                    String ua = "EinkWeather/" + curVer + " (Android)";
                    String tag = "";
                    String htmlUrl = "https://github.com/ahong717/Eink-weather/releases";
                    String notes = "";
                    String apkUrl = "";
                    try {
                        String jsonStr = WeatherRepository.httpGet(
                            "https://api.github.com/repos/ahong717/Eink-weather/releases/latest", ua
                        );
                        org.json.JSONObject rel = new org.json.JSONObject(jsonStr);
                        tag = rel.optString("tag_name", "");
                        htmlUrl = rel.optString("html_url", htmlUrl);
                        notes = rel.optString("body", "");
                        org.json.JSONArray assets = rel.optJSONArray("assets");
                        if (assets != null) {
                            for (int i = 0; i < assets.length(); i++) {
                                org.json.JSONObject a = assets.optJSONObject(i);
                                if (a == null) continue;
                                String name = a.optString("name", "");
                                if (name.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
                                    apkUrl = a.optString("browser_download_url", "");
                                    break;
                                }
                            }
                        }
                    } catch (Exception relErr) {
                        // Fallback to tags if no GitHub Release has been published yet (404)
                        String tagsStr = WeatherRepository.httpGet(
                            "https://api.github.com/repos/ahong717/Eink-weather/tags", ua
                        );
                        org.json.JSONArray tags = new org.json.JSONArray(tagsStr);
                        String bestTag = "";
                        String bestVer = "";
                        for (int i = 0; i < tags.length(); i++) {
                            String tn = tags.getJSONObject(i).optString("name", "");
                            String tv = (tn.startsWith("v") || tn.startsWith("V")) ? tn.substring(1) : tn;
                            if (bestTag.isEmpty() || isNewerVersion(tv, bestVer)) {
                                bestTag = tn;
                                bestVer = tv;
                            }
                        }
                        if (!bestTag.isEmpty()) {
                            tag = bestTag;
                            apkUrl = "https://github.com/ahong717/Eink-weather/raw/main/EinkWeather.apk";
                            htmlUrl = "https://github.com/ahong717/Eink-weather/tags";
                        }
                    }
                    String latestVer = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                    out.put("ok", true);
                    out.put("currentVersion", curVer);
                    out.put("latestVersion", latestVer);
                    out.put("tagName", tag);
                    out.put("hasUpdate", isNewerVersion(latestVer, curVer));
                    out.put("apkUrl", apkUrl);
                    out.put("htmlUrl", htmlUrl);
                    out.put("notes", notes);
                } catch (Exception e) {
                    try {
                        out.put("ok", false);
                        out.put("error", e.getMessage() != null ? e.getMessage() : "檢查更新失敗");
                    } catch (Exception ignored) {}
                }
                final String qOut = out.toString();
                if (webView != null) {
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onUpdateCheckResult && window.__onUpdateCheckResult(" + qOut + ")", null
                    ));
                }
            });
        }

        @JavascriptInterface
        public void downloadAndInstallApkAsync(final String apkUrl) {
            executor.execute(() -> {
                boolean ok = false;
                String msg = "";
                try {
                    java.io.File dir = getExternalFilesDir(null);
                    if (dir == null) throw new Exception("無法存取儲存空間");
                    java.io.File outFile = new java.io.File(dir, "eink_weather_update.apk");
                    java.net.URL url = new java.net.URL(apkUrl);
                    java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "EinkWeather/" + getAppVersion());
                    if (conn.getResponseCode() >= 400) {
                        throw new Exception("HTTP " + conn.getResponseCode());
                    }
                    try (java.io.InputStream in = conn.getInputStream();
                         java.io.FileOutputStream fos = new java.io.FileOutputStream(outFile)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) != -1) fos.write(buf, 0, n);
                    }
                    ok = true;
                    msg = "下載完成，正在開啟安裝程式";
                    runOnUiThread(() -> {
                        try {
                            Uri apkUri = Uri.parse("content://" + ApkFileProvider.AUTHORITY + "/eink_weather_update.apk");
                            Intent intent = new Intent(Intent.ACTION_VIEW);
                            intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
                            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(intent);
                        } catch (Exception ex) {
                            openExternalUrl(apkUrl);
                        }
                    });
                } catch (Exception e) {
                    ok = false;
                    msg = e.getMessage() != null ? e.getMessage() : "下載失敗";
                }
                final boolean fOk = ok;
                final String qMsg = org.json.JSONObject.quote(msg);
                if (webView != null) {
                    webView.post(() -> webView.evaluateJavascript(
                        "window.__onApkDownloadResult && window.__onApkDownloadResult(" + fOk + "," + qMsg + ")", null
                    ));
                }
            });
        }
    }

    private static boolean isNewerVersion(String latest, String current) {
        if (latest == null || latest.isEmpty()) return false;
        String[] a = latest.replaceAll("[^0-9.]", "").split("\\.");
        String[] b = (current == null ? "0" : current).replaceAll("[^0-9.]", "").split("\\.");
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int va = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int vb = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (va > vb) return true;
            if (va < vb) return false;
        }
        return false;
    }
}
