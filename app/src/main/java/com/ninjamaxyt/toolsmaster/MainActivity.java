package com.ninjamaxyt.toolsmaster;

import android.Manifest;
import android.app.ActivityManager;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.content.SharedPreferences;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;

import java.io.File;
import android.os.Environment;
import android.os.StatFs;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_SHIZUKU_PERM = 4001;
    private static final int REQ_PICK_AIR_ZIP = 3003;
    private static final int REQ_PICK_MODULE = 3010;
    private static final int REQ_POST_NOTIF = 5001;
    private static final String BGMI_PKG = "com.pubg.imobile";
    private static final String BGMI_AIR_PKG = "com.krafton.bgmilite";
    private volatile String activeGamePkg = BGMI_PKG;

    private boolean isPackageInstalledSafe(String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) return false;
        try {
            getPackageManager().getPackageInfo(pkg.trim(), 0);
            return true;
        } catch (Throwable ignored) {}
        try {
            return getPackageManager().getLaunchIntentForPackage(pkg.trim()) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private String getActiveGamePkg() {
        String saved = getSharedPreferences("tm_perf_prefs", MODE_PRIVATE).getString("active_game_pkg", "");
        if (saved != null && !saved.trim().isEmpty()) {
            activeGamePkg = saved.trim();
        }
        if (activeGamePkg == null || activeGamePkg.trim().isEmpty()) {
            activeGamePkg = BGMI_PKG;
        }
        return activeGamePkg;
    }

    private WebView webView;
    private Uri selectedAirZipUri;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private final Shizuku.OnRequestPermissionResultListener shizukuPermListener = (requestCode, grantResult) -> {
        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Shizuku grantResult=" + grantResult, Toast.LENGTH_SHORT).show());
        if (requestCode == REQ_SHIZUKU_PERM) {
            runOnUiThread(this::pushShizukuAndDeviceStateToWeb);
        }
    };

    private final Shizuku.OnBinderReceivedListener binderListener = () ->
            runOnUiThread(this::pushShizukuAndDeviceStateToWeb);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initWebUi();
        if (QuickBoostReceiver.isEnabled(this)) {
            QuickBoostReceiver.showPersistentNotification(this, "Tap to boost RAM & trim cache · or tap Boost & Clear");
        }
        handleQuickBoostIntent(getIntent());
        checkRemoteUpdateAndTrackStats();

    }

    // ------------------------------------------------------------------
    // Module manager helpers
    // ------------------------------------------------------------------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleQuickBoostIntent(intent);
    }

    private void handleQuickBoostIntent(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(QuickBoostReceiver.EXTRA_QUICK_BOOST, false)) return;
        intent.removeExtra(QuickBoostReceiver.EXTRA_QUICK_BOOST);
        worker.execute(() -> {
            boolean ready = false;
            for (int i = 0; i < 8; i++) {
                if (ModuleEngine.isShizukuReady()) { ready = true; break; }
                try { Thread.sleep(150); } catch (InterruptedException ignored) {}
            }
            if (!ready) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Enable Shizuku first to use Quick Boost", Toast.LENGTH_SHORT).show());
                return;
            }
            try {
                final String summary = ModuleEngine.runQuickRamAndCacheBoost(MainActivity.this);
                QuickBoostReceiver.showPersistentNotification(MainActivity.this, summary);
                runOnUiThread(() -> Toast.makeText(MainActivity.this, summary, Toast.LENGTH_SHORT).show());
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage());
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Boost failed: " + err, Toast.LENGTH_SHORT).show());
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIF && grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (QuickBoostReceiver.isEnabled(this)) {
                QuickBoostReceiver.showPersistentNotification(this, "Tap to boost RAM & trim cache · or tap Boost & Clear");
            }
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIF);
        }
    }

    /** JSON-quoted JS string literal (safe for quotes, newlines, backslashes). */
    private static String q(String s) {
        return JSONObject.quote(s == null ? "" : s);
    }

    private void runJs(final String js) {
        if (webView != null) webView.post(() -> webView.evaluateJavascript(js, null));
    }

    private void pushModuleList() {
        runJs("if(window.renderInstalledModules) window.renderInstalledModules("
                + q(ModuleEngine.getInstalledModulesJson(this)) + ");");
    }

    private void pushModuleStatus(String title, String detail) {
        runJs("if(window.onModuleInstallStatus) window.onModuleInstallStatus("
                + q(title) + "," + q(detail) + "," + q(ModuleEngine.getInstalledModulesJson(this)) + ");");
    }

    private void showTextDialog(String title, String text) {
        if (isFinishing()) return;
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextIsSelectable(true);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("Close", null).show();
    }

    private void handleModulePicked(final Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) {
        }
        final String name = ModuleEngine.resolveDisplayName(this, uri);
        runJs("if(window.onModuleFilePicked) window.onModuleFilePicked(" + q(name) + ");");
        worker.execute(() -> {
            final ModuleEngine.InspectionResult r = ModuleEngine.inspectUri(MainActivity.this, uri);
            runOnUiThread(() -> {
                if (!r.valid) {
                    String reason = r.errorReason == null ? "Unsupported package." : r.errorReason;
                    pushModuleStatus("Cannot install", reason);
                    ModuleEngine.postNotification(MainActivity.this, "Install blocked: " + name, reason, false);
                    showTextDialog("Cannot install", reason);
                } else {
                    confirmInstall(r);
                }
            });
        });
    }

    private ModuleEngine.InspectionResult pendingInstallResult = null;

    private String escJs(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\"", "\\\"")
                .replace("\n", " ")
                .replace("\r", "");
    }

    private void confirmInstall(final ModuleEngine.InspectionResult r) {
        if (isFinishing()) return;
        pendingInstallResult = r;
        if ("APK".equals(r.packageType)) {
            installApk(r);
            return;
        }
        long sz = (r.stagedZip != null && r.stagedZip.exists()) ? r.stagedZip.length() : 0L;
        String metaJson = "{"
                + "\"name\":\"" + escJs(r.name) + "\","
                + "\"fileName\":\"" + escJs(r.originalFileName) + "\","
                + "\"version\":\"" + escJs(r.version) + "\","
                + "\"author\":\"" + escJs(r.author) + "\","
                + "\"sizeBytes\":" + sz
                + "}";
        runJs("window.tmOpenInstallSheet && window.tmOpenInstallSheet(" + metaJson + ");");
    }

    private void doInstall(final ModuleEngine.InspectionResult r, final boolean autoEnable) {
        if (r == null) return;
        if ("APK".equals(r.packageType)) {
            installApk(r);
            return;
        }
        final String title = "Installing " + (r.originalFileName != null ? r.originalFileName : r.name);
        runOnUiThread(() -> {
            pushModuleStatus("Installing…", r.name == null ? "" : r.name);
            runJs("window.tmTermOpen && window.tmTermOpen('" + escJs(title) + "');");
        });
        worker.execute(() -> {
            try {
                ModuleEngine.installPluginStream(MainActivity.this, r, autoEnable, line -> {
                    final String safeLine = escJs(line);
                    runOnUiThread(() -> runJs("window.tmTermAppend && window.tmTermAppend('" + safeLine + "');"));
                });
                runOnUiThread(() -> {
                    pushModuleStatus("Installed", r.name + " v" + r.version);
                    runJs("window.tmTermDone && window.tmTermDone(true);");
                });
            } catch (Throwable t) {
                final String msg = escJs(String.valueOf(t.getMessage()));
                runOnUiThread(() -> {
                    pushModuleStatus("Install failed", msg);
                    runJs("window.tmTermAppend && window.tmTermAppend('ERROR: " + msg + "'); window.tmTermDone && window.tmTermDone(false);");
                });
            }
        });
    }

    private void installApk(ModuleEngine.InspectionResult r) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            pushModuleStatus("Permission needed",
                    "Allow \"Install unknown apps\" for Tools Master, then pick the APK again.");
            return;
        }
        try {
            ModuleEngine.launchApkInstaller(this, r.stagedZip);
            pushModuleStatus("APK installer opened", r.name);
        } catch (Throwable t) {
            pushModuleStatus("APK install failed", String.valueOf(t.getMessage()));
        }
    }

    private void openExternalUrl(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            Intent intent;
            if (url.startsWith("intent://")) {
                intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            } else {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            try {
                if (url.startsWith("intent://")) {
                    Intent fallback = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                    String fbUrl = fallback.getStringExtra("browser_fallback_url");
                    if (fbUrl != null && !fbUrl.isEmpty()) {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fbUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    }
                }
            } catch (Throwable ignored) {}
            Toast.makeText(this, "No app found to open link", Toast.LENGTH_SHORT).show();
        }
    }

    private class KsuWebBridge {
        private final WebView targetWv;
        private final String modDirPath;

        KsuWebBridge(WebView targetWv, String modDirPath) {
            this.targetWv = targetWv;
            this.modDirPath = modDirPath;
        }

        @JavascriptInterface
        public void exec(final String cmd, final String optionsJson, final String callbackName) {
            worker.execute(() -> {
                String cwd = modDirPath;
                try {
                    if (optionsJson != null && !optionsJson.trim().isEmpty()) {
                        JSONObject opt = new JSONObject(optionsJson);
                        if (opt.has("cwd") && !opt.isNull("cwd")) {
                            cwd = opt.getString("cwd");
                        }
                    }
                } catch (Throwable ignored) {}

                final ModuleEngine.KsuExecOutput res = ModuleEngine.runKsuCommand(cmd, cwd);
                if (callbackName == null || callbackName.isEmpty()) return;

                final String cbQuoted = JSONObject.quote(callbackName);
                final String outQuoted = JSONObject.quote(res.stdout == null ? "" : res.stdout);
                final String errQuoted = JSONObject.quote(res.stderr == null ? "" : res.stderr);
                final String js = "try{if(typeof window[" + cbQuoted + "]==='function'){window[" + cbQuoted + "](" + res.code + "," + outQuoted + "," + errQuoted + ");}}catch(e){}";

                runOnUiThread(() -> {
                    try {
                        targetWv.evaluateJavascript(js, null);
                    } catch (Throwable ignored) {}
                });
            });
        }
    }

    private void showWebroot(String moduleId) {
        java.io.File idx;
        try {
            idx = ModuleEngine.getModuleWebrootIndex(this, moduleId);
        } catch (Throwable t) {
            idx = null;
        }
        if (idx == null) {
            Toast.makeText(this, "This module has no WebUI", Toast.LENGTH_SHORT).show();
            return;
        }
        final String modDirPath = idx.getParentFile() != null && idx.getParentFile().getParentFile() != null
                ? idx.getParentFile().getParentFile().getAbsolutePath()
                : "";

        final WebView wv = new WebView(this);
        disableWebViewSelection(wv);
WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);

        wv.addJavascriptInterface(new KsuWebBridge(wv, modDirPath), "ksu");

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                Uri u = request != null ? request.getUrl() : null;
                return handleWebrootUri(u);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleWebrootUri(url != null ? Uri.parse(url) : null);
            }

            private boolean handleWebrootUri(Uri u) {
                if (u == null) return false;
                String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
                if ("http".equals(scheme) || "https".equals(scheme) || "tg".equals(scheme) || "intent".equals(scheme) || "market".equals(scheme)) {
                    openExternalUrl(u.toString());
                    return true;
                }
                return false;
            }
        });

        wv.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                WebView.HitTestResult hit = view.getHitTestResult();
                String extra = hit != null ? hit.getExtra() : null;
                if (extra != null && !extra.isEmpty()) {
                    openExternalUrl(extra);
                    return false;
                }
                WebView temp = new WebView(MainActivity.this);
                disableWebViewSelection(temp);
temp.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest req) {
                        if (req != null && req.getUrl() != null) openExternalUrl(req.getUrl().toString());
                        v.destroy();
                        return true;
                    }
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, String url) {
                        if (url != null) openExternalUrl(url);
                        v.destroy();
                        return true;
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(temp);
                resultMsg.sendToTarget();
                return true;
            }
        });

        wv.loadUrl("file://" + idx.getAbsolutePath());
        Dialog dlg = new Dialog(this, android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        dlg.setContentView(wv);
        dlg.setOnDismissListener(d -> wv.destroy());
        dlg.show();
    }

    private void initWebUi() {
        webView = new WebView(this);
        disableWebViewSelection(webView);
setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                syncWebVersionBadge(view);
                pushShizukuAndDeviceStateToWeb();
            }
        });

        webView.addJavascriptInterface(new NativeBridge(), "AndroidBridge");

        try {
            Shizuku.addBinderReceivedListenerSticky(binderListener);
            Shizuku.addRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {
        }

        webView.loadUrl("file:///android_asset/index.html");
        syncWebVersionBadge(webView);
    }

    private boolean isShizukuRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isShizukuConnectedAndGranted() {
        try {
            if (!Shizuku.pingBinder()) return false;
            if (Shizuku.isPreV11()) return false;
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void pushShizukuAndDeviceStateToWeb() {
        if (webView == null) return;

        boolean running = isShizukuRunning();
        boolean connected = isShizukuConnectedAndGranted();

        String statusText = connected ? "Running" : (running ? "Permission needed" : "Not connected");
        String chipText = connected
                ? "Shizuku service active"
                : (running ? "Shizuku running · Tap switch to allow" : "Waiting for Shizuku connection");

        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        long ramTotGb = Math.max(1L, mi.totalMem / (1024L * 1024L * 1024L));
        long ramAvailGb = mi.availMem / (1024L * 1024L * 1024L);
        long ramUsedGb = Math.max(0L, ramTotGb - ramAvailGb);
        int ramPct = (int) Math.min(100L, Math.max(0L, (ramUsedGb * 100L) / ramTotGb));

        StatFs stat = new StatFs(Environment.getExternalStorageDirectory().getPath());
        long stTotGb = Math.max(1L, stat.getTotalBytes() / (1024L * 1024L * 1024L));
        long stFreeGb = stat.getAvailableBytes() / (1024L * 1024L * 1024L);
        long stUsedGb = Math.max(0L, stTotGb - stFreeGb);
        int stPct = (int) Math.min(100L, Math.max(0L, (stUsedGb * 100L) / stTotGb));

        String kernel = System.getProperty("os.version");
        if (kernel == null || kernel.isEmpty()) kernel = "Unavailable";

        String json = "{"
                + "\"model\":\"" + escapeJs(Build.MANUFACTURER + " " + Build.MODEL) + "\","
                + "\"android\":\"Android " + escapeJs(Build.VERSION.RELEASE) + "\","
                + "\"kernel\":\"" + escapeJs(kernel) + "\","
                + "\"sdk\":\"SDK " + Build.VERSION.SDK_INT + "\","
                + "\"ramTotal\":\"" + ramTotGb + " GB\","
                + "\"ramUsed\":\"" + ramUsedGb + " GB\","
                + "\"ramFree\":\"" + ramAvailGb + " GB\","
                + "\"ramPct\":" + ramPct + ","
                + "\"storageTotal\":\"" + stTotGb + " GB\","
                + "\"storageUsed\":\"" + stUsedGb + " GB\","
                + "\"storageFree\":\"" + stFreeGb + " GB\","
                + "\"storagePct\":" + stPct
                + "}";

        String js = "if (window.onNativeShizukuUpdate) window.onNativeShizukuUpdate("
                + connected + ", '" + escapeJs(statusText) + "', '" + escapeJs(chipText) + "', '" + escapeJs(json) + "');";
        webView.post(() -> webView.evaluateJavascript(js, null));
    }

    private String escapeJs(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", "");
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkRemoteUpdateAndTrackStats();

        pushShizukuAndDeviceStateToWeb();
    }

    @Override
    public void onBackPressed() {
        if (activeForceDialog != null && activeForceDialog.isShowing()) return;
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeBinderReceivedListener(binderListener);
            Shizuku.removeRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {
        }
        worker.shutdown();
        netExecutor.shutdownNow();
        if (activeForceDialog != null) {
            try { activeForceDialog.dismiss(); } catch (Throwable ignored) {}
            activeForceDialog = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_MODULE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                handleModulePicked(data.getData());
            }
            return;
        }
        if (requestCode == REQ_PICK_AIR_ZIP && resultCode == RESULT_OK && data != null && data.getData() != null) {
            selectedAirZipUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(selectedAirZipUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            String name = "Selected Pack.zip";
            try (Cursor c = getContentResolver().query(selectedAirZipUri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && c.getString(idx) != null) name = c.getString(idx);
                }
            } catch (Throwable ignored) {
            }
            final String safeName = escapeJs(name);
            if (webView != null) {
                webView.post(() -> webView.evaluateJavascript(
                        "if(window.onAirZipPicked) window.onAirZipPicked('" + safeName + "');", null));
            }
        }
    }

    private class NativeBridge {

        @JavascriptInterface
        public void openExternalUrl(final String url) {
            runOnUiThread(() -> MainActivity.this.openExternalUrl(url));
        }

        @JavascriptInterface
        public void requestNotificationPermission() {
            runOnUiThread(MainActivity.this::requestNotificationPermissionIfNeeded);
        }

        @JavascriptInterface
        public void refreshShizukuStatus() {
            runOnUiThread(MainActivity.this::pushShizukuAndDeviceStateToWeb);
        }

        @JavascriptInterface
        public void requestShizukuPermission() {
            runOnUiThread(() -> {
                try {
                    if (!isShizukuRunning()) {
                        pushShizukuAndDeviceStateToWeb();
                        Toast.makeText(MainActivity.this, "Please start Shizuku service first", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (isShizukuConnectedAndGranted()) {
                        pushShizukuAndDeviceStateToWeb();
                        Toast.makeText(MainActivity.this, "Shizuku service running", Toast.LENGTH_SHORT).show();
                    } else {
                        Shizuku.requestPermission(REQ_SHIZUKU_PERM);
                    }
                } catch (Throwable t) {
                    pushShizukuAndDeviceStateToWeb();
                    Toast.makeText(MainActivity.this, "Shizuku error: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }

        // ---------------- Module manager bridge ----------------

        @JavascriptInterface
        public void openModulePicker() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                            "application/zip",
                            "application/x-zip-compressed",
                            "application/vnd.android.package-archive",
                            "application/x-sh",
                            "text/x-shellscript",
                            "application/octet-stream"
                    });
                    startActivityForResult(i, REQ_PICK_MODULE);
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, "Cannot open file picker: " + t.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void confirmPendingInstall(final boolean autoEnable) {
            runOnUiThread(() -> {
                if (pendingInstallResult != null) {
                    ModuleEngine.InspectionResult r = pendingInstallResult;
                    pendingInstallResult = null;
                    doInstall(r, autoEnable);
                }
            });
        }

        @JavascriptInterface
        public void cancelPendingInstall() {
            runOnUiThread(() -> {
                if (pendingInstallResult != null) {
                    ModuleEngine.deleteRecursive(pendingInstallResult.stagedZip);
                    pendingInstallResult = null;
                    pushModuleStatus("Cancelled", "Nothing was installed.");
                }
            });
        }

        @JavascriptInterface
        public void batchUninstallModules(final String idsCsv) {
            worker.execute(() -> {
                if (idsCsv == null || idsCsv.trim().isEmpty()) return;
                for (String raw : idsCsv.split(",")) {
                    String id = raw.trim();
                    if (id.isEmpty()) continue;
                    try {
                        ModuleEngine.uninstallModule(MainActivity.this, id);
                    } catch (Throwable ignored) {}
                }
                runOnUiThread(() -> pushModuleStatus("Uninstalled", "Selected modules removed."));
            });
        }

        @JavascriptInterface
        public boolean isQuickBoostNotifEnabled() {
            return QuickBoostReceiver.isEnabled(MainActivity.this);
        }

        @JavascriptInterface
        public void setQuickBoostNotifEnabled(final boolean enable) {
            runOnUiThread(() -> {
                QuickBoostReceiver.setEnabled(MainActivity.this, enable);
                Toast.makeText(MainActivity.this,
                        enable ? "Notification Quick Boost Enabled" : "Notification Quick Boost Hidden",
                        Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public String getQuickBoostExcludes() {
            return QuickBoostReceiver.getCustomExcludes(MainActivity.this);
        }

        @JavascriptInterface
        public void setQuickBoostExcludes(final String csv) {
            QuickBoostReceiver.setCustomExcludes(MainActivity.this, csv);
            runOnUiThread(() -> Toast.makeText(MainActivity.this, "Saved Quick Boost whitelist", Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void refreshInstalledModules() {
            worker.execute(MainActivity.this::pushModuleList);
        }

        @JavascriptInterface
        public void toggleInstalledModule(final String id, final boolean enable) {
            worker.execute(() -> {
                try {
                    String note = ModuleEngine.toggleModule(MainActivity.this, id, enable);
                    runOnUiThread(() -> pushModuleStatus(enable ? "Enabled" : "Disabled", note));
                } catch (Throwable t) {
                    final String msg = String.valueOf(t.getMessage());
                    runOnUiThread(() -> pushModuleStatus("Toggle failed", msg));
                }
            });
        }

        @JavascriptInterface
        public void runInstalledModule(final String id) {
            final String safeTitle = id.replace("'", "");
            runOnUiThread(() -> {
                pushModuleStatus("Running action…", id);
                runJs("window.tmTermOpen && window.tmTermOpen('Action · " + safeTitle + "');");
            });
            worker.execute(() -> {
                try {
                    ModuleEngine.runActionStream(MainActivity.this, id, line -> {
                        final String escLine = line
                                .replace("\\", "\\\\")
                                .replace("'", "\\'")
                                .replace("\n", " ")
                                .replace("\r", "");
                        runOnUiThread(() -> runJs("window.tmTermAppend && window.tmTermAppend('" + escLine + "');"));
                    });
                    runOnUiThread(() -> {
                        pushModuleStatus("Action finished", id);
                        runJs("window.tmTermDone && window.tmTermDone(true);");
                    });
                } catch (Throwable t) {
                    final String msg = String.valueOf(t.getMessage())
                            .replace("\\", "\\\\")
                            .replace("'", "\\'")
                            .replace("\n", " ");
                    runOnUiThread(() -> {
                        pushModuleStatus("Action failed", msg);
                        runJs("window.tmTermAppend && window.tmTermAppend('ERROR: " + msg + "'); window.tmTermDone && window.tmTermDone(false);");
                    });
                }
            });
        }

        @JavascriptInterface
        public void openModuleWebroot(final String id) {
            runOnUiThread(() -> showWebroot(id));
        }

        @JavascriptInterface
        public void showInstalledModuleLogs(final String id) {
            worker.execute(() -> {
                String text;
                try {
                    text = ModuleEngine.readModuleLogs(MainActivity.this, id);
                } catch (Throwable t) {
                    text = "Unable to read logs: " + t.getMessage();
                }
                final String shown = text;
                runOnUiThread(() -> showTextDialog("Logs · " + id, shown));
            });
        }

        @JavascriptInterface
        public void uninstallInstalledModule(final String id) {
            runOnUiThread(() -> {
                if (isFinishing()) return;
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Uninstall module?")
                        .setMessage("Remove " + id + " and its files? uninstall.sh will run first if present.")
                        .setPositiveButton("Uninstall", (d, w) -> worker.execute(() -> {
                            try {
                                String r = ModuleEngine.uninstallModule(MainActivity.this, id);
                                runOnUiThread(() -> pushModuleStatus("Uninstalled", r));
                            } catch (Throwable t) {
                                final String msg = String.valueOf(t.getMessage());
                                runOnUiThread(() -> pushModuleStatus("Uninstall failed", msg));
                            }
                        }))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }

        @JavascriptInterface
        public void toggleGamingBoost(final boolean enable) {
            new Thread(() -> {
                try {
                    if (!isShizukuConnectedAndGranted()) {
                        runOnUiThread(() -> {
                            Toast.makeText(MainActivity.this, "Enable Shizuku Service first", Toast.LENGTH_SHORT).show();
                            runJs("if(window.onGamingBoostResult) window.onGamingBoostResult(false);");
                        });
                        return;
                    }
                    ConfigEngine.setGamingBoost(getActiveGamePkg(), enable);
                    getSharedPreferences("tm_perf_state", MODE_PRIVATE).edit().putBoolean("gaming_boost", enable).apply();
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this,
                                enable ? "Gaming Boost Active (Max FPS & Smooth UI)" : "Restored to Normal Default",
                                Toast.LENGTH_SHORT).show();
                        runJs("if(window.onGamingBoostResult) window.onGamingBoostResult(" + enable + ");");
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this, "Boost error: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                        runJs("if(window.onGamingBoostResult) window.onGamingBoostResult(false);");
                    });
                }
            }).start();
        }

        @JavascriptInterface
        public boolean getGamingBoostState() {
            return getSharedPreferences("tm_perf_state", MODE_PRIVATE).getBoolean("gaming_boost", false);
        }

                @JavascriptInterface
        public void applySystemProfile(final String profile) {
            new Thread(() -> {
                try {
                    if (!isShizukuConnectedAndGranted()) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Enable Shizuku Service first", Toast.LENGTH_SHORT).show());
                        return;
                    }
                    final String log = ConfigEngine.applyTuningProfile(profile);
                    getSharedPreferences("tm_perf_prefs", MODE_PRIVATE).edit().putString("active_profile", profile).apply();
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this, "Profile applied: " + profile.toUpperCase(), Toast.LENGTH_SHORT).show();
                        runJs("if(window.onTuningLog) window.onTuningLog(" + org.json.JSONObject.quote(log) + ", '" + profile + "');");
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "Error: " + t.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        }

        @JavascriptInterface
        public String getSavedProfile() {
            return getSharedPreferences("tm_perf_prefs", MODE_PRIVATE).getString("active_profile", "normal");
        }

        @JavascriptInterface
        public void setDisplayScaling(final String preset) {
            new Thread(() -> {
                try {
                    if (!isShizukuConnectedAndGranted()) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Enable Shizuku Service first", Toast.LENGTH_SHORT).show());
                        return;
                    }
                    android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
                    getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                    final String log = ConfigEngine.applyResolutionPreset(preset, dm.widthPixels, dm.heightPixels, dm.densityDpi);
                    runOnUiThread(() -> {
                        runJs("if(window.onDisplayScaled) window.onDisplayScaled('" + preset + "', " + org.json.JSONObject.quote(log) + ");");
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "Display error: " + t.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        }

        @JavascriptInterface
        public void runGameShaderCompile(final String pkg) {
            new Thread(() -> {
                try {
                    if (!isShizukuConnectedAndGranted()) {
                        runOnUiThread(() -> {
                            Toast.makeText(MainActivity.this, "Enable Shizuku Service first", Toast.LENGTH_SHORT).show();
                            runJs("if(window.onShaderCompiled) window.onShaderCompiled(false, 'Shizuku not connected');");
                        });
                        return;
                    }
                    final String log = ConfigEngine.compileGameShaders(pkg);
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this, "Game Shaders & Mode Optimized!", Toast.LENGTH_SHORT).show();
                        runJs("if(window.onShaderCompiled) window.onShaderCompiled(true, " + org.json.JSONObject.quote(log) + ");");
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this, "Compile error: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                        runJs("if(window.onShaderCompiled) window.onShaderCompiled(false, " + org.json.JSONObject.quote("Error: " + t.getMessage()) + ");");
                    });
                }
            }).start();
        }

                @JavascriptInterface
        public String getInstalledAppsJson() {
            try {
                PackageManager pm = getPackageManager();
                java.util.List<android.content.pm.ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
                android.content.SharedPreferences prefs = getSharedPreferences("tm_app_battery_modes", MODE_PRIVATE);
                java.util.List<org.json.JSONObject> list = new java.util.ArrayList<>();
                for (android.content.pm.ApplicationInfo ai : apps) {
                    if (ai.packageName.equals(getPackageName())) continue;
                    boolean isSystem = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
                    if (isSystem) continue;
                    String label = pm.getApplicationLabel(ai).toString();
                    String iconB64 = "";
                    try {
                        android.graphics.drawable.Drawable d = pm.getApplicationIcon(ai);
                        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(72, 72, android.graphics.Bitmap.Config.ARGB_8888);
                        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
                        d.setBounds(0, 0, 72, 72);
                        d.draw(canvas);
                        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, baos);
                        iconB64 = "data:image/png;base64," + android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP);
                        bmp.recycle();
                    } catch (Throwable ignored) {}
                    org.json.JSONObject obj = new org.json.JSONObject();
                    obj.put("name", label);
                    obj.put("pkg", ai.packageName);
                    obj.put("icon", iconB64);
                    obj.put("mode", prefs.getString(ai.packageName, "optimized"));
                    list.add(obj);
                }
                java.util.Collections.sort(list, (a, b) -> a.optString("name").compareToIgnoreCase(b.optString("name")));
                org.json.JSONArray arr = new org.json.JSONArray();
                for (org.json.JSONObject o : list) arr.put(o);
                return arr.toString();
            } catch (Throwable t) {
                return "[]";
            }
        }

        @JavascriptInterface
        public void setSingleAppBatteryMode(final String pkg, final String mode) {
            new Thread(() -> {
                try {
                    if (!isShizukuConnectedAndGranted()) {
                        runOnUiThread(() -> {
                            Toast.makeText(MainActivity.this, "Enable Shizuku Service first", Toast.LENGTH_SHORT).show();
                        });
                        return;
                    }
                    java.util.List<String> single = java.util.Collections.singletonList(pkg);
                    ConfigEngine.applyAppBatteryMode(single, mode);
                    getSharedPreferences("tm_app_battery_modes", MODE_PRIVATE).edit().putString(pkg, mode).apply();
                    final String label = "unrestricted".equals(mode) ? "Unrestricted" : ("restricted".equals(mode) ? "Restricted" : "Optimized");
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this, label + " set for " + pkg, Toast.LENGTH_SHORT).show();
                        runJs("if(window.onSingleBatteryModeApplied) window.onSingleBatteryModeApplied('" + pkg + "', '" + mode + "');");
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "Error: " + t.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        }

        @JavascriptInterface
        public void clearAirZip() {
            selectedAirZipUri = null;
            new Thread(() -> {
                try {
                    String paks = "/storage/emulated/0/Android/data/" + getActiveGamePkg() + "/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved/Paks";
                    String cmd = "rm -rf " + paks + "/puffer_temp/* && find " + paks + " -maxdepth 1 -type f ! -name 'filelist.json' ! -name 'version.ini' -delete";
                    if (isShizukuConnectedAndGranted()) {
                        ConfigEngine.resetToDefault(getActiveGamePkg(), true);
                    }
                    runOnUiThread(() -> Toast.makeText(
                        MainActivity.this, "Potato Graphics removed from Paks", Toast.LENGTH_SHORT
                    ).show());
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(
                        MainActivity.this, "Remove error: " + t.getMessage(), Toast.LENGTH_SHORT
                    ).show());
                }
            }).start();
        }

        @JavascriptInterface
        public void pickAirZipFile() {
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/zip");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream"
                });
                startActivityForResult(intent, REQ_PICK_AIR_ZIP);
            });
        }

        @JavascriptInterface
        public boolean isGameInstalled(final String pkg) {
            return isPackageInstalledSafe(pkg);
        }

        @JavascriptInterface
        public void setTargetGamePackage(final String pkg) {
            if (pkg == null || pkg.trim().isEmpty()) return;
            activeGamePkg = pkg.trim();
            getSharedPreferences("tm_perf_prefs", MODE_PRIVATE).edit().putString("active_game_pkg", activeGamePkg).apply();
        }

        @JavascriptInterface
        public void applyBgmiSettings(String cfgJson) {
            new Thread(() -> {
                try {
                    if (!isShizukuConnectedAndGranted()) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Enable Shizuku Service first", Toast.LENGTH_SHORT).show());
                        return;
                    }

                    JSONObject o = new JSONObject(cfgJson);
                    final String targetPkg = getActiveGamePkg();
                    if (!isPackageInstalledSafe(targetPkg)) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Game not installed (" + targetPkg + ")", Toast.LENGTH_LONG).show());
                        return;
                    }
                    String quality = o.optString("quality", "Smooth");
                    String res = o.optString("resolution", "Default").replace("×", "x");
                    int fps = Integer.parseInt(o.optString("fps", "60 FPS").replaceAll("[^0-9]", ""));
                    String styleStr = o.optString("style", "Colorful");
                    int style = styleStr.equals("Classic") ? 1
                            : styleStr.equals("Colorful") ? 2
                            : styleStr.equals("Realistic") ? 3
                            : styleStr.equals("Soft") ? 4 : 5;
                    boolean shadows = o.optBoolean("shadows", false);
                    boolean aa = o.optBoolean("aa", false);
                    String aaLvl = o.optString("aaLevel", "Default");
                    int aaMode = aa ? (aaLvl.equals("4x") ? 2 : 1) : 0;

                    boolean isAir = (selectedAirZipUri != null);
                    if (isAir) {
                        ConfigEngine.deployAirExclusiveZip(MainActivity.this, targetPkg, selectedAirZipUri, true);
                    }

                    int gfx = isAir ? 1
                            : ("Super Smooth".equals(quality) ? 1
                            : "Smooth".equals(quality) ? 2
                            : "Balanced".equals(quality) ? 3
                            : "HD".equals(quality) ? 4 : 5);

                    ConfigEngine.patchAndApplyLive(MainActivity.this, targetPkg, res, gfx, fps, style, shadows, aaMode, true);

                    runOnUiThread(() -> Toast.makeText(
                            MainActivity.this,
                            isAir ? "Air Exclusive applied to BGMI" : "BGMI settings applied",
                            Toast.LENGTH_SHORT
                    ).show());
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "Apply error: " + t.getMessage(), Toast.LENGTH_LONG).show());
                }
            }).start();
        }
    }

    private void tmSaveBgmiPrefs(String jsonStr) {
        try {
            getSharedPreferences("tm_bgmi_state", MODE_PRIVATE)
                .edit()
                .putString("bgmi_settings_json", jsonStr == null ? "" : jsonStr)
                .apply();
        } catch (Throwable ignored) {}
    }

    private String tmLoadBgmiPrefs() {
        try {
            return getSharedPreferences("tm_bgmi_state", MODE_PRIVATE)
                .getString("bgmi_settings_json", "");
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static final String UPDATE_JSON_URL =
            "https://gist.githubusercontent.com/bgmilove92382-sketch/2ade31df9db0c8f4ebbcc315f37f22eb/raw/update.json";
    private static final String STATS_NS = "bgmilove92382-sketch-toolsmaster";
    private Dialog activeForceDialog = null;

    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();
    private long lastUpdateCheckMs = 0L;
    private boolean visitCountedThisLaunch = false;

    private void checkRemoteUpdateAndTrackStats() {
        long now = System.currentTimeMillis();
        if (now - lastUpdateCheckMs < 10000L) return; // onCreate+onResume both call this
        lastUpdateCheckMs = now;
        final boolean countVisit = !visitCountedThisLaunch;
        visitCountedThisLaunch = true;
        if (netExecutor.isShutdown()) return;
        try {
            netExecutor.execute(() -> {
                fetchAndEvaluateUpdateConfig();          // update check first, never blocked by stats
                if (countVisit) trackAppVisitAndUser();
            });
        } catch (Throwable ignored) {
        }
    }

    private static final String STATS_WS = "bgmilove92382-sketchs-team-6489";
    private static final String STATS_KEY = "ut_gaUjld9DYyanznmafti3XTRF1TJASh1kYoos2Abx";
    private static final String STATS_BASE = "https://api.counterapi.dev/v2/";

    private long tmCounter(String name, String action) {
        HttpURLConnection c = null;
        try {
            String url = STATS_BASE + STATS_WS + "/" + name
                    + (action.isEmpty() ? "" : "/" + action);
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/json");
            if (!STATS_KEY.isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + STATS_KEY);
            }

            int code = c.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (is != null) {
                byte[] buf = new byte[1024];
                int n;
                while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
                is.close();
            }
            String body = bos.toString("UTF-8");
            if (code != 200) {
                Log.w("TM-Stats", name + " HTTP " + code + " " + body);
                return -1;
            }
            return new JSONObject(body).getJSONObject("data").optLong("up_count", -1);
        } catch (Throwable t) {
            Log.w("TM-Stats", name + " failed: " + t.getMessage());
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void trackAppVisitAndUser() {
        SharedPreferences sp = getSharedPreferences("tm_stats", MODE_PRIVATE);
        boolean firstInstall = !sp.getBoolean("user_counted", false);

        long users = tmCounter("tm-users-6489a", firstInstall ? "up" : "");
        if (firstInstall && users >= 0) sp.edit().putBoolean("user_counted", true).apply();

        long visits = tmCounter("tm-visits-6489", "up");

        Log.d("TM-Stats", "users=" + users + " visits=" + visits);
    }

    private void fetchAndEvaluateUpdateConfig() {
        try {
            String raw = httpGetJson(UPDATE_JSON_URL + "?t=" + System.currentTimeMillis());
            if (raw == null || raw.trim().isEmpty()) return;
            JSONObject obj = new JSONObject(raw.trim());
            int latestCode = obj.optInt("latestVersionCode", 1);
            String latestName = obj.optString("latestVersionName", "");
            boolean force = obj.optBoolean("forceUpdate", false);
            String title = obj.optString("title", "Update Available!");
            String tgUrl = obj.optString("telegramUrl", "https://t.me/ninjamaxyt92");
            JSONArray notesArr = obj.optJSONArray("whatsNew");

            int currentCode = getCurrentVersionCodeSafe();
            String currentName = getCurrentVersionNameSafe();

            if (force && currentCode < latestCode) {
                StringBuilder bullets = new StringBuilder();
                if (notesArr != null && notesArr.length() > 0) {
                    for (int i = 0; i < notesArr.length(); i++) {
                        String line = notesArr.optString(i, "").trim();
                        if (!line.isEmpty()) {
                            bullets.append("• ").append(line).append("\n");
                        }
                    }
                } else {
                    bullets.append("• New features & stability improvements");
                }
                final String finalTitle = title;
                final String finalOldVer = "Old Version " + currentName + " (" + currentCode + ")";
                final String finalNewVer = "New Version " + (latestName.isEmpty() ? ("v" + latestCode) : latestName);
                final String finalBullets = bullets.toString().trim();
                final String finalTg = (tgUrl == null || tgUrl.trim().isEmpty()) ? "https://t.me/ninjamaxyt92" : tgUrl.trim();

                runOnUiThread(() -> showNonSkippableUpdateDialog(finalTitle, finalOldVer, finalNewVer, finalBullets, finalTg));
            } else {
                runOnUiThread(() -> {
                    if (activeForceDialog != null && activeForceDialog.isShowing()) {
                        try { activeForceDialog.dismiss(); } catch (Throwable ignored) {}
                        activeForceDialog = null;
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }

    private int getCurrentVersionCodeSafe() {
        try {
            return BuildConfig.VERSION_CODE;
        } catch (Throwable t) {
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                if (Build.VERSION.SDK_INT >= 28) return (int) pi.getLongVersionCode();
                return pi.versionCode;
            } catch (Throwable ignored) {
                return 1;
            }
        }
    }

    private String getCurrentVersionNameSafe() {
        try {
            return BuildConfig.VERSION_NAME;
        } catch (Throwable t) {
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                return pi.versionName != null ? pi.versionName : "1.0.0";
            } catch (Throwable ignored) {
                return "1.0.0";
            }
        }
    }

    private String httpGetJson(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("User-Agent", "ToolsMaster-Updater");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void showNonSkippableUpdateDialog(String title, String oldVer, String newVer, String whatsNewText, String tgUrl) {
        if (isFinishing() || isDestroyed()) return;
        if (activeForceDialog != null && activeForceDialog.isShowing()) return;

        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * d);

        Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        dlg.setCancelable(false);
        dlg.setCanceledOnTouchOutside(false);
        dlg.setOnKeyListener((dialogInterface, keyCode, event) -> keyCode == android.view.KeyEvent.KEYCODE_BACK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(android.view.Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#B3000000"));
        root.setPadding(pad, pad, pad, pad);

        GradientDrawable cardBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#181038"), Color.parseColor("#2A1254"), Color.parseColor("#131A3A")}
        );
        cardBg.setCornerRadius(24 * d);
        cardBg.setStroke((int) (2 * d), Color.parseColor("#7C3AED"));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(android.view.Gravity.CENTER_VERTICAL);

        android.widget.ImageView iconView = new android.widget.ImageView(this);
        int iconSize = (int) (54 * d);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.rightMargin = (int) (14 * d);
        iconView.setLayoutParams(iconLp);
        iconView.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));

        LinearLayout metaCol = new LinearLayout(this);
        metaCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(19);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);

        TextView tvApp = new TextView(this);
        tvApp.setText("Tools Master");
        tvApp.setTextColor(Color.parseColor("#E2E8F0"));
        tvApp.setTextSize(13);

        TextView tvOld = new TextView(this);
        tvOld.setText(oldVer);
        tvOld.setTextColor(Color.parseColor("#CBD5E1"));
        tvOld.setTextSize(12);

        TextView tvNew = new TextView(this);
        tvNew.setText(newVer);
        tvNew.setTextColor(Color.parseColor("#A5F3FC"));
        tvNew.setTextSize(12);
        tvNew.setTypeface(null, android.graphics.Typeface.BOLD);

        metaCol.addView(tvTitle);
        metaCol.addView(tvApp);
        metaCol.addView(tvOld);
        metaCol.addView(tvNew);

        topRow.addView(iconView);
        topRow.addView(metaCol);

        TextView tvNotesHdr = new TextView(this);
        tvNotesHdr.setText("\nWhat's New ✦");
        tvNotesHdr.setTextColor(Color.WHITE);
        tvNotesHdr.setTextSize(15);
        tvNotesHdr.setTypeface(null, android.graphics.Typeface.BOLD);

        TextView tvNotes = new TextView(this);
        tvNotes.setText(whatsNewText);
        tvNotes.setTextColor(Color.parseColor("#F1F5F9"));
        tvNotes.setTextSize(13);
        tvNotes.setLineSpacing(4 * d, 1.0f);

        TextView tvForceNote = new TextView(this);
        tvForceNote.setText("\nRequired update — please update via Telegram to continue.");
        tvForceNote.setTextColor(Color.parseColor("#FDA4AF"));
        tvForceNote.setTextSize(12);

        Button btnUpdate = new Button(this);
        btnUpdate.setText("UPDATE NOW");
        btnUpdate.setAllCaps(true);
        btnUpdate.setTextColor(Color.WHITE);
        btnUpdate.setTextSize(14);
        btnUpdate.setTypeface(null, android.graphics.Typeface.BOLD);

        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#3B82F6"), Color.parseColor("#8B5CF6")}
        );
        btnBg.setCornerRadius(14 * d);
        btnUpdate.setBackground(btnBg);

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (int) (48 * d)
        );
        btnLp.topMargin = (int) (16 * d);
        btnUpdate.setLayoutParams(btnLp);

        btnUpdate.setOnClickListener(v -> openExternalUrl(tgUrl));

        card.addView(topRow);
        card.addView(tvNotesHdr);
        card.addView(tvNotes);
        card.addView(tvForceNote);
        card.addView(btnUpdate);

        root.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        dlg.setContentView(root, new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        dlg.setOnDismissListener(di -> { if (activeForceDialog == dlg) activeForceDialog = null; });
        dlg.show();
        activeForceDialog = dlg;
    }


    
    // tm-block-webview-selection
    private void disableWebViewSelection(android.webkit.WebView target) {
        if (target == null) return;
        target.setLongClickable(false);
        target.setOnLongClickListener(v -> true);
        target.setOnCreateContextMenuListener((menu, v, menuInfo) -> {});
    }

    private void syncWebVersionBadge(android.webkit.WebView webView) {
        if (webView == null) return;
        final String ver = getCurrentVersionNameSafe();
        final String label = ver.startsWith("v") || ver.startsWith("V") ? ver : ("v" + ver);
        final String js = "(function(){var el=document.getElementById('appVersionBadge');if(el){el.textContent='APP VERSION · " + label.replace("'", "\\'") + "';}})();";
        webView.post(() -> {
            try {
                webView.evaluateJavascript(js, null);
            } catch (Throwable ignored) {
            }
        });
    }

}
