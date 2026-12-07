package com.ninjamaxyt.toolsmaster;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;

import androidx.core.app.NotificationCompat;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

public class ModuleEngine {

    public static final String CHANNEL_ID = "toolsmaster_modules";
    private static final int NOTIF_ID = 7011;

    public static class InspectionResult {
        public boolean valid;
        public String packageType;
        public String id;
        public String name;
        public String version;
        public String versionCode;
        public String author;
        public String description;
        public String errorReason;
        public boolean hasAction;
        public boolean hasService;
        public boolean hasPostFs;
        public boolean hasUninstall;
        public boolean hasCustomize;
        public boolean hasWebroot;
        public File stagedZip;
        public String originalFileName;
    }

    public static File getBaseDir(Context ctx) {
        // Shizuku scripts run as the shell user, which cannot read /data/data/<pkg>/files.
        // App-specific external storage is readable by both the app and the shell user.
        File root = ctx.getExternalFilesDir(null);
        if (root == null) root = ctx.getFilesDir();
        File dir = new File(root, "ToolsMaster");
        new File(dir, "plugins/installed").mkdirs();
        new File(dir, "cache/modules").mkdirs();
        new File(dir, "backups").mkdirs();
        new File(dir, "logs/installation").mkdirs();
        return dir;
    }

    public static void ensureNotificationChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "Tools Master Modules",
                        NotificationManager.IMPORTANCE_DEFAULT
                );
                ch.setDescription("Module installation and execution status");
                nm.createNotificationChannel(ch);
            }
        }
    }

    public static void postNotification(Context ctx, String title, String text, boolean ongoing) {
        try {
            ensureNotificationChannel(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                    .setOngoing(ongoing)
                    .setAutoCancel(!ongoing);
            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable ignored) {
        }
    }

    public static String resolveDisplayName(Context ctx, Uri uri) {
        String name = "package.zip";
        try (Cursor c = ctx.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && c.getString(idx) != null) {
                    name = c.getString(idx);
                }
            }
        } catch (Throwable ignored) {
        }
        return name;
    }

    public static InspectionResult inspectUri(Context ctx, Uri uri) {
        InspectionResult res = new InspectionResult();
        File base = getBaseDir(ctx);
        String displayName = resolveDisplayName(ctx, uri);
        res.originalFileName = displayName;

        File cacheDir = new File(base, "cache/modules");
        deleteRecursive(cacheDir);
        cacheDir.mkdirs();

        String safeName = displayName.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (safeName.isEmpty()) safeName = "upload.bin";
        File staged = new File(cacheDir, safeName);

        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(staged)) {
            if (in == null) {
                res.packageType = "INVALID";
                res.errorReason = "Unable to open selected file stream.";
                return res;
            }
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                total += n;
            }
            if (total == 0) {
                res.packageType = "INVALID";
                res.errorReason = "Selected file is empty (0 bytes).";
                return res;
            }
        } catch (Exception e) {
            res.packageType = "INVALID";
            res.errorReason = "Failed to read file: " + e.getMessage();
            return res;
        }

        res.stagedZip = staged;
        String lower = displayName.toLowerCase(Locale.US);

        if (lower.endsWith(".apk")) {
            res.valid = true;
            res.packageType = "APK";
            res.name = displayName;
            res.version = "APK Package";
            return res;
        }

        if (lower.endsWith(".sh")) {
            res.valid = true;
            res.packageType = "SHELL_SCRIPT";
            res.name = displayName;
            res.id = safeName.replaceAll("\\.sh$", "");
            res.version = "1.0";
            res.author = "Local Script";
            res.description = "Standalone shell script package";
            res.hasAction = true;
            return res;
        }

        boolean hasUpdateBinary = false;
        boolean hasUpdaterScript = false;
        boolean hasKsuOrApatchMarker = false;
        boolean hasSystemDir = false;
        String modulePropText = null;
        int entryCount = 0;

        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(staged)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                String ename = entry.getName();
                if (isUnsafeZipPath(ename)) {
                    res.packageType = "INVALID";
                    res.errorReason = "Security error: ZIP path traversal detected (" + ename + ").";
                    return res;
                }
                String norm = ename.replace("\\", "/");
                if (norm.equals("META-INF/com/google/android/update-binary")) hasUpdateBinary = true;
                if (norm.equals("META-INF/com/google/android/updater-script")) hasUpdaterScript = true;
                if (norm.contains("kernelsu") || norm.contains("apatch") || norm.equals("boot-completed.sh")) {
                    hasKsuOrApatchMarker = true;
                }
                if (norm.equals("system/") || norm.startsWith("system/")) {
                    hasSystemDir = true;
                }
                if (norm.equals("customize.sh") || norm.endsWith("/customize.sh")) res.hasCustomize = true;
                if (norm.equals("action.sh") || norm.endsWith("/action.sh")) res.hasAction = true;
                if (norm.equals("service.sh") || norm.endsWith("/service.sh")) res.hasService = true;
                if (norm.equals("post-fs-data.sh") || norm.endsWith("/post-fs-data.sh")) res.hasPostFs = true;
                if (norm.equals("uninstall.sh") || norm.endsWith("/uninstall.sh")) res.hasUninstall = true;
                if (norm.startsWith("webroot/") || norm.contains("/webroot/")) res.hasWebroot = true;

                if (norm.equals("module.prop") || norm.endsWith("/module.prop")) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] b = new byte[2048];
                    int r;
                    while ((r = zis.read(b)) != -1) baos.write(b, 0, r);
                    modulePropText = baos.toString(StandardCharsets.UTF_8.name());
                }
                zis.closeEntry();
            }
        } catch (Exception e) {
            res.packageType = "INVALID";
            res.errorReason = "Corrupted or invalid ZIP archive: " + e.getMessage();
            return res;
        }

        if (entryCount == 0) {
            res.packageType = "INVALID";
            res.errorReason = "ZIP archive contains no entries.";
            return res;
        }

        if (modulePropText != null) {
            Map<String, String> props = parseProp(modulePropText);
            res.id = props.getOrDefault("id", "").trim();
            res.name = props.getOrDefault("name", displayName).trim();
            res.version = props.getOrDefault("version", "1.0").trim();
            res.versionCode = props.getOrDefault("versionCode", "1").trim();
            res.author = props.getOrDefault("author", "Unknown").trim();
            res.description = props.getOrDefault("description", "").trim();
            String mode = props.getOrDefault("mode", "").toLowerCase(Locale.US);
            String type = props.getOrDefault("type", "").toLowerCase(Locale.US);

            if (hasKsuOrApatchMarker || mode.contains("ksu") || mode.contains("apatch")) {
                res.packageType = "KERNELSU_APATCH";
                res.errorReason = "KernelSU / APatch module detected. Requires KernelSU/APatch root manager; unsupported in non-root mode.";
                return res;
            }

            boolean explicitlyNonRoot = mode.contains("nonroot") || mode.contains("non-root")
                    || mode.contains("axmanager") || mode.contains("axeron") || mode.contains("shizuku")
                    || type.contains("nonroot") || type.contains("plugin") || type.contains("axeron")
                    || res.id.toLowerCase(Locale.US).contains("kurux")
                    || res.id.toLowerCase(Locale.US).contains("axeron");

            if ((hasUpdateBinary || hasUpdaterScript || hasSystemDir) && !explicitlyNonRoot) {
                res.packageType = "MAGISK";
                res.errorReason = "Root Required / Unsupported in non-root mode (Magisk systemless module detected).";
                return res;
            }

            if (res.id.isEmpty() || !res.id.matches("[a-zA-Z0-9._-]+")) {
                res.packageType = "INVALID";
                res.errorReason = "Invalid or missing module 'id' in module.prop.";
                return res;
            }

            res.valid = true;
            res.packageType = "PLUGIN";
            return res;
        }

        if (hasUpdateBinary || hasUpdaterScript) {
            res.packageType = "MAGISK";
            res.errorReason = "Root Required / Unsupported in non-root mode (Flashable Magisk/Recovery ZIP).";
            return res;
        }

        res.packageType = "INVALID";
        res.errorReason = "Unsupported ZIP: missing module.prop metadata for Tools Master non-root plugin runtime.";
        return res;
    }

    public static void launchApkInstaller(Context ctx, File apkFile) throws Exception {
        Uri contentUri = FileProvider.getUriForFile(
                ctx,
                ctx.getPackageName() + ".fileprovider",
                apkFile
        );
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(intent);
    }

    public static String installPluginStream(Context ctx, InspectionResult info, boolean runPostInstallHooks, LineCallback cb) throws Exception {
        if (info == null || !info.valid || info.stagedZip == null || !info.stagedZip.exists()) {
            throw new Exception("Invalid plugin staging package.");
        }
        String dispName = (info.name != null && !info.name.isEmpty()) ? info.name : info.id;
        String dispAuthor = (info.author != null && !info.author.isEmpty()) ? info.author : "Unknown";
        if (cb != null) {
            cb.onLine(dispName);
            cb.onLine("by " + dispAuthor);
            cb.onLine("- Extracting module files");
        }

        File base = getBaseDir(ctx);
        File installedRoot = new File(base, "plugins/installed");
        File targetDir = new File(installedRoot, info.id);
        File backupDir = new File(base, "backups/" + info.id + "_" + System.currentTimeMillis());
        boolean hadPreviousInstall = false;
        StringBuilder log = new StringBuilder();
        log.append("[").append(nowStr()).append("] ").append(dispName).append(" by ").append(dispAuthor).append("\n");

        if (targetDir.exists()) {
            copyRecursive(targetDir, backupDir);
            hadPreviousInstall = true;
        }

        File tempExtract = new File(base, "cache/extract_" + info.id);
        deleteRecursive(tempExtract);
        tempExtract.mkdirs();

        try {
            if ("SHELL_SCRIPT".equals(info.packageType)) {
                File dstScript = new File(tempExtract, "action.sh");
                copyFile(info.stagedZip, dstScript);
                String prop = "id=" + info.id + "\nname=" + info.name + "\nversion=" + info.version
                        + "\nversionCode=1\nauthor=Local\ndescription=Shell script plugin\nmode=nonroot\n";
                writeUtf8(new File(tempExtract, "module.prop"), prop);
            } else {
                String canonicalRoot = tempExtract.getCanonicalPath() + File.separator;
                try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(info.stagedZip)))) {
                    ZipEntry ze;
                    while ((ze = zis.getNextEntry()) != null) {
                        String name = ze.getName().replace('\\', '/');
                        if (isUnsafeZipPath(name)) throw new Exception("Blocked unsafe ZIP path: " + name);
                        File outFile = new File(tempExtract, name);
                        if (!outFile.getCanonicalPath().startsWith(canonicalRoot)
                                && !outFile.getCanonicalPath().equals(tempExtract.getCanonicalPath())) {
                            throw new Exception("Path traversal blocked: " + name);
                        }
                        if (ze.isDirectory()) {
                            outFile.mkdirs();
                        } else {
                            if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                                byte[] buf = new byte[8192];
                                int len;
                                while ((len = zis.read(buf)) != -1) fos.write(buf, 0, len);
                            }
                        }
                        zis.closeEntry();
                    }
                }
                File directProp = new File(tempExtract, "module.prop");
                if (!directProp.exists()) {
                    File[] kids = tempExtract.listFiles();
                    if (kids != null && kids.length == 1 && kids[0].isDirectory()
                            && new File(kids[0], "module.prop").exists()) {
                        File nested = kids[0];
                        File flat = new File(base, "cache/flat_" + info.id);
                        deleteRecursive(flat);
                        copyRecursive(nested, flat);
                        deleteRecursive(tempExtract);
                        tempExtract = flat;
                    }
                }
            }

            if (!new File(tempExtract, "module.prop").exists()) {
                throw new Exception("module.prop missing after extraction.");
            }

            String[] scripts = {"customize.sh", "action.sh", "service.sh", "post-fs-data.sh", "uninstall.sh"};
            for (String s : scripts) {
                File sf = new File(tempExtract, s);
                if (sf.exists()) {
                    sf.setReadable(true, false);
                    sf.setExecutable(true, false);
                }
            }

            deleteRecursive(targetDir);
            copyRecursive(tempExtract, targetDir);
            deleteRecursive(tempExtract);

            JSONObject state = new JSONObject();
            state.put("id", info.id);
            state.put("name", info.name);
            state.put("version", info.version);
            state.put("versionCode", info.versionCode == null ? "1" : info.versionCode);
            state.put("author", info.author == null ? "Unknown" : info.author);
            state.put("description", info.description == null ? "" : info.description);
            state.put("enabled", runPostInstallHooks);
            state.put("installedAt", nowStr());
            state.put("hasAction", new File(targetDir, "action.sh").exists());
            state.put("hasService", new File(targetDir, "service.sh").exists());
            state.put("hasUninstall", new File(targetDir, "uninstall.sh").exists());
            state.put("bannerUrl", getModuleBannerUrl(ctx, info.id));
            state.put("hasWebroot", new File(targetDir, "webroot/index.html").exists());
            writeUtf8(new File(targetDir, ".tm_state.json"), state.toString(2));

            // Only customize.sh failure aborts & rolls back the installation
            File custSh = new File(targetDir, "customize.sh");
            if (custSh.exists()) {
                ScriptExecResult rCust = executePluginScriptDetailed(ctx, targetDir, custSh, info.stagedZip, cb);
                log.append(rCust.output).append("\n");
                if (rCust.exitCode != 0) {
                    if (cb != null) cb.onLine("[exit " + rCust.exitCode + "]");
                    throw new Exception("customize.sh exited with code " + rCust.exitCode);
                }
            }

            // post-fs-data.sh and service.sh log warnings on non-zero exit without failing install
            if (runPostInstallHooks) {
                File postFs = new File(targetDir, "post-fs-data.sh");
                if (postFs.exists()) {
                    ScriptExecResult rPost = executePluginScriptDetailed(ctx, targetDir, postFs, info.stagedZip, cb);
                    log.append(rPost.output).append("\n");
                    if (rPost.exitCode != 0) {
                        String warn = "[warn] post-fs-data.sh exited with " + rPost.exitCode;
                        log.append(warn).append("\n");
                        if (cb != null) cb.onLine(warn);
                    }
                }
                File serviceSh = new File(targetDir, "service.sh");
                if (serviceSh.exists()) {
                    if (cb != null) cb.onLine("- Running service.sh");
                    ScriptExecResult rSvc = executePluginScriptDetailed(ctx, targetDir, serviceSh, info.stagedZip, cb);
                    log.append(rSvc.output).append("\n");
                    if (rSvc.exitCode != 0) {
                        String warn = "[warn] service.sh exited with " + rSvc.exitCode;
                        log.append(warn).append("\n");
                        if (cb != null) cb.onLine(warn);
                    }
                }
            }

            if (cb != null) cb.onLine("- Done");
            writeInstallLog(ctx, info.id, log.toString());
            return log.toString();
        } catch (Exception e) {
            // Rollback failed installation cleanly
            deleteRecursive(tempExtract);
            deleteRecursive(targetDir);
            if (hadPreviousInstall && backupDir.exists()) {
                try {
                    copyRecursive(backupDir, targetDir);
                    if (cb != null) cb.onLine("- Rolled back to previous module version");
                } catch (Throwable ignored) {}
            } else if (cb != null) {
                cb.onLine("- Rolled back incomplete installation");
            }
            writeInstallLog(ctx, info.id != null ? info.id : "failed", log.toString() + "\nFAILED: " + e.getMessage());
            throw e;
        }
    }

    public static String installPlugin(Context ctx, InspectionResult info, boolean runPostInstallHooks) throws Exception {
        if (info == null || !info.valid || info.stagedZip == null || !info.stagedZip.exists()) {
            throw new Exception("Invalid plugin staging package.");
        }

        postNotification(ctx, "Installing Module: " + info.name, "Extracting and validating plugin files...", true);

        File base = getBaseDir(ctx);
        File installedRoot = new File(base, "plugins/installed");
        File targetDir = new File(installedRoot, info.id);
        File backupDir = new File(base, "backups/" + info.id + "_" + System.currentTimeMillis());

        StringBuilder log = new StringBuilder();
        log.append("[").append(nowStr()).append("] Installing ").append(info.name)
           .append(" (").append(info.id).append(" v").append(info.version).append(")\n");

        if (targetDir.exists()) {
            copyRecursive(targetDir, backupDir);
            log.append("Backed up previous installation to ").append(backupDir.getName()).append("\n");
        }

        File tempExtract = new File(base, "cache/extract_" + info.id);
        deleteRecursive(tempExtract);
        tempExtract.mkdirs();

        try {
            if ("SHELL_SCRIPT".equals(info.packageType)) {
                File dstScript = new File(tempExtract, "action.sh");
                copyFile(info.stagedZip, dstScript);
                String prop = "id=" + info.id + "\nname=" + info.name + "\nversion=" + info.version
                        + "\nversionCode=1\nauthor=Local\ndescription=Shell script plugin\nmode=nonroot\n";
                writeUtf8(new File(tempExtract, "module.prop"), prop);
            } else {
                String canonicalRoot = tempExtract.getCanonicalPath() + File.separator;
                try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(info.stagedZip)))) {
                    ZipEntry ze;
                    while ((ze = zis.getNextEntry()) != null) {
                        String name = ze.getName().replace("\\", "/");
                        if (isUnsafeZipPath(name)) {
                            throw new Exception("Blocked unsafe ZIP path: " + name);
                        }
                        File outFile = new File(tempExtract, name);
                        if (!outFile.getCanonicalPath().startsWith(canonicalRoot)
                                && !outFile.getCanonicalPath().equals(tempExtract.getCanonicalPath())) {
                            throw new Exception("Path traversal blocked: " + name);
                        }
                        if (ze.isDirectory()) {
                            outFile.mkdirs();
                        } else {
                            if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                                byte[] buf = new byte[8192];
                                int len;
                                while ((len = zis.read(buf)) != -1) fos.write(buf, 0, len);
                            }
                        }
                        zis.closeEntry();
                    }
                }

                File directProp = new File(tempExtract, "module.prop");
                if (!directProp.exists()) {
                    File[] kids = tempExtract.listFiles();
                    if (kids != null && kids.length == 1 && kids[0].isDirectory()
                            && new File(kids[0], "module.prop").exists()) {
                        File nested = kids[0];
                        File flat = new File(base, "cache/flat_" + info.id);
                        deleteRecursive(flat);
                        copyRecursive(nested, flat);
                        deleteRecursive(tempExtract);
                        tempExtract = flat;
                    }
                }
            }

            if (!new File(tempExtract, "module.prop").exists()) {
                throw new Exception("module.prop missing after extraction.");
            }

            String[] scripts = {"customize.sh", "action.sh", "service.sh", "post-fs-data.sh", "uninstall.sh"};
            for (String s : scripts) {
                File sf = new File(tempExtract, s);
                if (sf.exists()) {
                    sf.setReadable(true, false);
                    sf.setExecutable(true, false);
                }
            }

            deleteRecursive(targetDir);
            copyRecursive(tempExtract, targetDir);
            deleteRecursive(tempExtract);

            JSONObject state = new JSONObject();
            state.put("id", info.id);
            state.put("name", info.name);
            state.put("version", info.version);
            state.put("versionCode", info.versionCode == null ? "1" : info.versionCode);
            state.put("author", info.author == null ? "Unknown" : info.author);
            state.put("description", info.description == null ? "" : info.description);
            state.put("enabled", true);
            state.put("installedAt", nowStr());
            state.put("hasAction", new File(targetDir, "action.sh").exists());
            state.put("hasService", new File(targetDir, "service.sh").exists());
            state.put("hasUninstall", new File(targetDir, "uninstall.sh").exists());
            state.put("bannerUrl", getModuleBannerUrl(ctx, info.id));
            state.put("hasWebroot", new File(targetDir, "webroot/index.html").exists());
            writeUtf8(new File(targetDir, ".tm_state.json"), state.toString(2));

            log.append("Extracted files to ").append(targetDir.getAbsolutePath()).append("\n");

            if (runPostInstallHooks) {
                File custSh = new File(targetDir, "customize.sh");
                if (custSh.exists()) {
                    log.append("--- Running customize.sh ---\n");
                    log.append(executePluginScript(ctx, targetDir, custSh)).append("\n");
                }
                File postFs = new File(targetDir, "post-fs-data.sh");
                if (postFs.exists()) {
                    log.append("--- Running post-fs-data.sh ---\n");
                    log.append(executePluginScript(ctx, targetDir, postFs)).append("\n");
                }
                File serviceSh = new File(targetDir, "service.sh");
                if (serviceSh.exists()) {
                    log.append("--- Running service.sh ---\n");
                    log.append(executePluginScript(ctx, targetDir, serviceSh)).append("\n");
                }
            }

            log.append("Installation completed successfully.\n");
            writeInstallLog(ctx, info.id, log.toString());
            postNotification(ctx, "Installed: " + info.name, "v" + info.version + " installed successfully.", false);
            return log.toString();

        } catch (Exception e) {
            deleteRecursive(tempExtract);
            log.append("ERROR: ").append(e.getMessage()).append("\n");
            writeInstallLog(ctx, info.id != null ? info.id : "failed", log.toString());
            postNotification(ctx, "Installation Failed", info.name + ": " + e.getMessage(), false);
            throw e;
        }
    }

    public static class ScriptExecResult {
        public final int exitCode;
        public final String output;
        public ScriptExecResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }

    public interface LineCallback {
        void onLine(String line);
    }

    private static File buildWrapperScript(File moduleDir, File scriptFile, File zipFile) throws Exception {
        File wrapper = new File(moduleDir, ".tm_wrapper_" + scriptFile.getName() + ".sh");
        String modPath = moduleDir.getAbsolutePath().replace("\"", "\\\"");
        String zipPath = (zipFile != null && zipFile.exists())
                ? zipFile.getAbsolutePath().replace("\"", "\\\"")
                : "";
        String targetPath = scriptFile.getAbsolutePath().replace("\"", "\\\"");

        StringBuilder sh = new StringBuilder();
        sh.append("#!/system/bin/sh\n");
        sh.append("ui_print() { echo \"$1\"; }\n");
        sh.append("abort() { echo \"$1\"; exit 1; }\n");
        sh.append("set_perm() { chmod \"$4\" \"$1\" 2>/dev/null; chown \"$2:$3\" \"$1\" 2>/dev/null; }\n");
        sh.append("set_perm_recursive() { chmod -R \"$5\" \"$1\" 2>/dev/null; chown -R \"$2:$3\" \"$1\" 2>/dev/null; }\n");
        sh.append("export AXERON=true\n");
        sh.append("export AXERONVER=10000\n");
        sh.append("export KSU=false\n");
        sh.append("export MAGISK_VER=\"AxManager\"\n");
        sh.append("export MAGISK_VER_CODE=27000\n");
        sh.append("export BOOTMODE=true\n");
        sh.append("export MODPATH=\"").append(modPath).append("\"\n");
        sh.append("export MODDIR=\"").append(modPath).append("\"\n");
        sh.append("export ZIPFILE=\"").append(zipPath).append("\"\n");
        sh.append("export TM_RUNTIME=1\n");
        sh.append("cd \"$MODPATH\" 2>/dev/null || true\n");
        sh.append(". \"").append(targetPath).append("\"\n");

        writeUtf8(wrapper, sh.toString());
        wrapper.setReadable(true, false);
        wrapper.setExecutable(true, false);
        return wrapper;
    }

    public static ScriptExecResult executePluginScriptDetailed(Context ctx, File moduleDir, File scriptFile, File zipFile, LineCallback cb) throws Exception {
        if (!scriptFile.exists()) {
            throw new Exception("Script not found: " + scriptFile.getName());
        }
        File wrapper = buildWrapperScript(moduleDir, scriptFile, zipFile);
        String cmd = "sh \"" + wrapper.getAbsolutePath() + "\" 2>&1";
        try {
            if (isShizukuReady()) {
                Method newProcess = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
                newProcess.setAccessible(true);
                ShizukuRemoteProcess proc = (ShizukuRemoteProcess) newProcess.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
                if (proc == null) throw new Exception("Shizuku process creation failed.");
                BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append("\n");
                    if (cb != null) cb.onLine(line);
                }
                int code = proc.waitFor();
                return new ScriptExecResult(code, sb.toString().trim());
            } else {
                Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
                BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append("\n");
                    if (cb != null) cb.onLine(line);
                }
                int code = p.waitFor();
                return new ScriptExecResult(code, sb.toString().trim());
            }
        } finally {
            try { wrapper.delete(); } catch (Throwable ignored) {}
        }
    }

    public static String executePluginScriptStream(Context ctx, File moduleDir, File scriptFile, LineCallback cb) throws Exception {
        ScriptExecResult res = executePluginScriptDetailed(ctx, moduleDir, scriptFile, null, cb);
        if (cb != null) cb.onLine("[exit " + res.exitCode + "]");
        if (res.exitCode != 0) {
            throw new Exception("Script " + scriptFile.getName() + " failed (exit " + res.exitCode + ")");
        }
        return res.output;
    }

    public static String runActionStream(Context ctx, String moduleId, LineCallback cb) throws Exception {
        File modDir = new File(getBaseDir(ctx), "plugins/installed/" + safeId(moduleId));
        File action = new File(modDir, "action.sh");
        if (!action.exists()) throw new Exception("This module has no action.sh script.");
        String out = executePluginScriptStream(ctx, modDir, action, cb);
        writeInstallLog(ctx, moduleId, "[" + nowStr() + "] action.sh output:\n" + out + "\n");
        return out;
    }

    public static long dirSize(File f) {
        if (f == null || !f.exists()) return 0L;
        if (f.isFile()) return f.length();
        long sum = 0L;
        File[] list = f.listFiles();
        if (list != null) {
            for (File c : list) sum += dirSize(c);
        }
        return sum;
    }

    public static String executePluginScript(Context ctx, File moduleDir, File scriptFile) throws Exception {
        if (!scriptFile.exists()) {
            throw new Exception("Script not found: " + scriptFile.getName());
        }
        String cmd = "MODDIR=\"" + moduleDir.getAbsolutePath() + "\" TM_RUNTIME=1 sh \"" + scriptFile.getAbsolutePath() + "\" 2>&1";
        if (isShizukuReady()) {
            return runShizukuCommand(cmd);
        } else {
            return runLocalShellCommand(cmd);
        }
    }

    public static String runAction(Context ctx, String moduleId) throws Exception {
        File modDir = new File(getBaseDir(ctx), "plugins/installed/" + safeId(moduleId));
        File action = new File(modDir, "action.sh");
        if (!action.exists()) throw new Exception("This module has no action.sh script.");
        String out = executePluginScript(ctx, modDir, action);
        writeInstallLog(ctx, moduleId, "[" + nowStr() + "] action.sh output:\n" + out + "\n");
        return out;
    }

    public static String toggleModule(Context ctx, String moduleId, boolean enable) throws Exception {
        File modDir = new File(getBaseDir(ctx), "plugins/installed/" + safeId(moduleId));
        File stateFile = new File(modDir, ".tm_state.json");
        if (!stateFile.exists()) throw new Exception("Module metadata missing.");
        JSONObject st = new JSONObject(readUtf8(stateFile));
        st.put("enabled", enable);
        writeUtf8(stateFile, st.toString(2));
        String note = enable ? "Module enabled." : "Module disabled.";
        if (enable && new File(modDir, "service.sh").exists()) {
            String out = executePluginScript(ctx, modDir, new File(modDir, "service.sh"));
            note = "Enabled & service.sh executed:\n" + out;
        }
        writeInstallLog(ctx, moduleId, "[" + nowStr() + "] " + note + "\n");
        return note;
    }

    public static String uninstallModule(Context ctx, String moduleId) throws Exception {
        File modDir = new File(getBaseDir(ctx), "plugins/installed/" + safeId(moduleId));
        if (!modDir.exists()) throw new Exception("Module directory not found.");
        StringBuilder out = new StringBuilder();
        File uninst = new File(modDir, "uninstall.sh");
        if (uninst.exists()) {
            try {
                out.append(executePluginScript(ctx, modDir, uninst)).append("\n");
            } catch (Exception e) {
                out.append("uninstall.sh warning: ").append(e.getMessage()).append("\n");
            }
        }
        deleteRecursive(modDir);
        writeInstallLog(ctx, moduleId, "[" + nowStr() + "] Uninstalled " + moduleId + "\n" + out);
        postNotification(ctx, "Module Uninstalled", moduleId + " removed.", false);
        return "Uninstalled " + moduleId;
    }

    public static String getInstalledModulesJson(Context ctx) {
        JSONArray arr = new JSONArray();
        File root = new File(getBaseDir(ctx), "plugins/installed");
        File[] dirs = root.listFiles();
        if (dirs != null) {
            for (File d : dirs) {
                if (!d.isDirectory()) continue;
                File stFile = new File(d, ".tm_state.json");
                try {
                    if (stFile.exists()) {
                        JSONObject existing = new JSONObject(readUtf8(stFile));
                        existing.put("sizeBytes", dirSize(d));
                        arr.put(existing);
                    } else if (new File(d, "module.prop").exists()) {
                        Map<String, String> p = parseProp(readUtf8(new File(d, "module.prop")));
                        JSONObject o = new JSONObject();
                        o.put("sizeBytes", dirSize(d));
                        o.put("id", p.getOrDefault("id", d.getName()));
                        o.put("name", p.getOrDefault("name", d.getName()));
                        o.put("version", p.getOrDefault("version", "1.0"));
                        o.put("author", p.getOrDefault("author", "Unknown"));
                        o.put("description", p.getOrDefault("description", ""));
                        o.put("enabled", true);
                        o.put("hasAction", new File(d, "action.sh").exists());
                        o.put("bannerUrl", getModuleBannerUrl(ctx, d.getName()));
                        arr.put(o);
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return arr.toString();
    }

    public static String readModuleLogs(Context ctx, String moduleId) {
        File f = new File(getBaseDir(ctx), "logs/installation/" + safeId(moduleId) + ".log");
        if (!f.exists()) return "No logs recorded yet for " + moduleId;
        try {
            return readUtf8(f);
        } catch (Exception e) {
            return "Unable to read logs: " + e.getMessage();
        }
    }

    private static void writeInstallLog(Context ctx, String moduleId, String text) {
        try {
            File f = new File(getBaseDir(ctx), "logs/installation/" + safeId(moduleId) + ".log");
            try (FileOutputStream fos = new FileOutputStream(f, true)) {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    /** Rejects ids coming from JavaScript that could escape the plugins directory. */
    private static String safeId(String id) {
        if (id == null || !id.matches("[a-zA-Z0-9._-]+") || id.equals(".") || id.equals("..")) {
            throw new IllegalArgumentException("Invalid module id");
        }
        return id;
    }

    /** True only for real traversal segments ("..") or absolute paths, not names like "a..b". */
    private static boolean isUnsafeZipPath(String name) {
        String n = name.replace("\\", "/");
        if (n.startsWith("/")) return true;
        for (String seg : n.split("/")) {
            if (seg.equals("..")) return true;
        }
        return false;
    }

    public static class KsuExecOutput {
        public final int code;
        public final String stdout;
        public final String stderr;
        public KsuExecOutput(int code, String stdout, String stderr) {
            this.code = code;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    public static KsuExecOutput runKsuCommand(String command, String cwd) {
        try {
            String effectiveCmd = command == null ? "" : command;
            if (cwd != null && !cwd.isEmpty()) {
                java.io.File modDir = new java.io.File(cwd);
                String modId = modDir.getName();
                String axPrefix1 = "/data/user_de/0/com.android.shell/axeron/plugins/" + modId;
                String axPrefix2 = "/data/data/com.android.shell/axeron/plugins/" + modId;
                effectiveCmd = effectiveCmd
                        .replace(axPrefix1, modDir.getAbsolutePath())
                        .replace(axPrefix2, modDir.getAbsolutePath());
            }
            String fullCmd = (cwd != null && !cwd.isEmpty())
                    ? "cd \"" + cwd.replace("\"", "\\\"") + "\" 2>/dev/null; " + effectiveCmd
                    : effectiveCmd;

            final java.io.InputStream inStream;
            final java.io.InputStream errStream;
            final Process localProc;
            final ShizukuRemoteProcess shizukuProc;

            if (isShizukuReady()) {
                Method newProcess = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
                newProcess.setAccessible(true);
                shizukuProc = (ShizukuRemoteProcess) newProcess.invoke(null, new String[]{"sh", "-c", fullCmd}, null, null);
                if (shizukuProc == null) return new KsuExecOutput(1, "", "Shizuku process creation failed");
                localProc = null;
                inStream = shizukuProc.getInputStream();
                errStream = shizukuProc.getErrorStream();
            } else {
                shizukuProc = null;
                localProc = new ProcessBuilder("sh", "-c", fullCmd).start();
                inStream = localProc.getInputStream();
                errStream = localProc.getErrorStream();
            }

            final StringBuilder errBuf = new StringBuilder();
            Thread errReader = new Thread(() -> {
                try {
                    errBuf.append(readStream(errStream));
                } catch (Throwable ignored) {}
            });
            errReader.start();

            String out = readStream(inStream);
            int code = (shizukuProc != null) ? shizukuProc.waitFor() : localProc.waitFor();
            errReader.join(1500);
            return new KsuExecOutput(code, out, errBuf.toString());
        } catch (Throwable t) {
            return new KsuExecOutput(1, "", String.valueOf(t.getMessage()));
        }
    }

    public static String runQuickRamAndCacheBoost(Context ctx) throws Exception {
        if (!isShizukuReady()) {
            throw new Exception("Shizuku is not connected");
        }
        String myPkg = ctx.getPackageName();
        StringBuilder extraCase = new StringBuilder();
        String customCsv = QuickBoostReceiver.getCustomExcludes(ctx);
        if (customCsv != null && !customCsv.trim().isEmpty()) {
            for (String raw : customCsv.split("[,\\s]+")) {
                String p = raw.trim().replaceAll("[^a-zA-Z0-9._*]", "");
                if (!p.isEmpty()) {
                    extraCase.append("|").append(p);
                }
            }
        }

        String script = ""
                + "COUNT=0\n"
                + "for pkg in $(pm list packages -3 2>/dev/null | cut -d: -f2); do\n"
                + "  case \"$pkg\" in\n"
                + "    \"" + myPkg + "\"|moe.shizuku.privileged.api|me.bmax.apatch|me.weishu.kernelsu|com.topjohnwu.magisk|com.termux|frb.axeron.manager|com.sunprot.manager|com.whatsapp|com.whatsapp.w4b|org.telegram.messenger|com.pubg.imobile|com.krafton.bgmilite|com.tencent.ig|com.dts.freefireth|com.dts.freefiremax|skynet.cputhrottlingtest|com.antutu.*|com.google.android.inputmethod.*" + extraCase.toString() + ") continue ;;\n"
                + "  esac\n"
                + "  cmd activity force-stop \"$pkg\" 2>/dev/null && COUNT=$((COUNT+1))\n"
                + "done\n"
                + "am kill-all 2>/dev/null\n"
                + "pm trim-caches 999G 2>/dev/null\n"
                + "echo \"Stopped $COUNT apps & cleared cache\"\n";

        KsuExecOutput res = runKsuCommand(script, null);
        String out = (res.stdout == null ? "" : res.stdout.trim());
        if (out.isEmpty()) out = "Background apps stopped & cache cleared";
        return "Boosted! " + out;
    }

    public static boolean isShizukuReady() {
        try {
            if (!Shizuku.pingBinder()) return false;
            if (Shizuku.isPreV11()) return false;
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String runShizukuCommand(String command) throws Exception {
        Method newProcess = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        newProcess.setAccessible(true);
        ShizukuRemoteProcess proc = (ShizukuRemoteProcess) newProcess.invoke(null, new String[]{"sh", "-c", command}, null, null);
        if (proc == null) throw new Exception("Shizuku process creation failed.");
        String output = readStream(proc.getInputStream());
        String err = readStream(proc.getErrorStream());
        int code = proc.waitFor();
        if (code != 0 && output.isEmpty() && !err.isEmpty()) {
            throw new Exception("Shizuku exit " + code + ": " + err.trim());
        }
        return output.isEmpty() ? "(OK, exit " + code + ")" : output.trim();
    }

    private static String runLocalShellCommand(String command) throws Exception {
        Process p = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
        String output = readStream(p.getInputStream());
        int code = p.waitFor();
        return output.isEmpty() ? "(Local runtime exit " + code + ")" : output.trim();
    }

    private static String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) {
            sb.append(line).append("\n");
        }
        return sb.toString();
    }

    private static Map<String, String> parseProp(String content) {
        Map<String, String> map = new LinkedHashMap<>();
        if (content == null) return map;
        for (String line : content.split("\\r?\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#") || !t.contains("=")) continue;
            int eq = t.indexOf('=');
            map.put(t.substring(0, eq).trim(), t.substring(eq + 1).trim());
        }
        return map;
    }

    private static String nowStr() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    private static String readUtf8(File f) throws Exception {
        byte[] data = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            int off = 0, r;
            while (off < data.length && (r = fis.read(data, off, data.length - off)) != -1) off += r;
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    private static void writeUtf8(File f, String s) throws Exception {
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        if (dst.getParentFile() != null) dst.getParentFile().mkdirs();
        try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
    }

    private static void copyRecursive(File src, File dst) throws Exception {
        if (src.isDirectory()) {
            dst.mkdirs();
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) copyRecursive(c, new File(dst, c.getName()));
            }
        } else {
            copyFile(src, dst);
        }
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }

    public static File getModuleWebrootIndex(Context ctx, String moduleId) {
        File f = new File(getBaseDir(ctx), "plugins/installed/" + safeId(moduleId) + "/webroot/index.html");
        return f.exists() ? f : null;
    }


    public static String getModuleBannerUrl(Context ctx, String moduleId) {
        File modDir = new File(getBaseDir(ctx), "plugins/installed/" + moduleId);
        String[] candidates = {
            "banner.png", "banner.jpg", "banner.jpeg", "banner.webp",
            "wallpaper.png", "wallpaper.jpg", "wallpaper.webp",
            "webroot/kurumi.jpg", "webroot/ninja_hypercore.jpg"
        };
        for (String rel : candidates) {
            File f = new File(modDir, rel);
            if (f.exists() && f.isFile() && f.length() > 0) {
                return "file://" + f.getAbsolutePath();
            }
        }
        return "";
    }

}
