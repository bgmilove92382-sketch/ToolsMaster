package com.ninjamaxyt.toolsmaster;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import android.os.Environment;
import android.os.StatFs;
import android.provider.OpenableColumns;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import rikka.shizuku.Shizuku;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_SHIZUKU_PERM = 4001;
    private static final int REQ_PICK_AIR_ZIP = 3003;
    private static final String BGMI_PKG = "com.pubg.imobile";

    private WebView webView;
    private Uri selectedAirZipUri;

    private final Shizuku.OnRequestPermissionResultListener shizukuPermListener = (requestCode, grantResult) -> {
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
    }

    private void initWebUi() {
        webView = new WebView(this);
        setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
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
            if (Shizuku.isPreV11()) return true;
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
        pushShizukuAndDeviceStateToWeb();
    }

    @Override
    public void onBackPressed() {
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
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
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
        public void applyBgmiSettings(String cfgJson) {
            new Thread(() -> {
                try {
                    if (!isShizukuConnectedAndGranted()) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Enable Shizuku Service first", Toast.LENGTH_SHORT).show());
                        return;
                    }

                    JSONObject o = new JSONObject(cfgJson);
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

                    boolean isAir = "Air Exclusive (Beta)".equals(quality);
                    if (isAir) {
                        ConfigEngine.deployAirExclusiveZip(MainActivity.this, BGMI_PKG, selectedAirZipUri, true);
                    }

                    int gfx = isAir ? 1
                            : ("Super Smooth".equals(quality) ? 1
                            : "Smooth".equals(quality) ? 2
                            : "Balanced".equals(quality) ? 3
                            : "HD".equals(quality) ? 4 : 5);

                    ConfigEngine.patchAndApplyLive(MainActivity.this, BGMI_PKG, res, gfx, fps, style, shadows, aaMode, true);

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
}
