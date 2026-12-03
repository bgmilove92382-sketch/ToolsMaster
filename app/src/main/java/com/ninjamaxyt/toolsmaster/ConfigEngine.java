package com.ninjamaxyt.toolsmaster;

import android.content.Context;
import android.os.Environment;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import rikka.shizuku.Shizuku;

public class ConfigEngine {

    public static void patchAndApplyLive(Context ctx, String pkg, String resolution, int gfx, int fps, int style, boolean useShizuku) throws Exception {
        String baseGameDir = Environment.getExternalStorageDirectory().getAbsolutePath()
                + "/Android/data/" + pkg + "/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved";
        String targetCfg = baseGameDir + "/Config/Android";
        String targetSav = baseGameDir + "/SaveGames";

        File workDir = new File(ctx.getCacheDir(), "live_patch");
        deleteRecursive(workDir);
        workDir.mkdirs();

        File localSav = new File(workDir, "Active.sav");
        File localGus = new File(workDir, "GameUserSettings.ini");

        // Step 1: Pull existing live game files from device (or fallback to assets if game never opened)
        if (useShizuku) {
            String pullCmd = "mkdir -p '" + workDir.getAbsolutePath() + "' && "
                    + "(cp -f '" + targetSav + "/Active.sav' '" + localSav.getAbsolutePath() + "' 2>/dev/null || true) && "
                    + "(cp -f '" + targetCfg + "/GameUserSettings.ini' '" + localGus.getAbsolutePath() + "' 2>/dev/null || true) && "
                    + "chmod -R 777 '" + workDir.getAbsolutePath() + "'";
            runShizukuShell(pullCmd);
        } else {
            File extSav = new File(targetSav, "Active.sav");
            File extGus = new File(targetCfg, "GameUserSettings.ini");
            if (extSav.exists()) copyFile(extSav, localSav);
            if (extGus.exists()) copyFile(extGus, localGus);
        }

        byte[] savBytes = localSav.exists() && localSav.length() > 100
                ? readFileBytes(localSav)
                : readAssetBytes(ctx, "Active.sav");

        byte[] gusBytes = localGus.exists() && localGus.length() > 20
                ? readFileBytes(localGus)
                : readAssetBytes(ctx, "GameUserSettings.ini");

        // Step 2: Live in-place binary patch on Active.sav
        patchSavIntProperty(savBytes, "BattleFPS", fps);
        patchSavIntProperty(savBytes, "BattleRenderQuality", gfx);
        patchSavIntProperty(savBytes, "LobbyRenderQuality", gfx);
        patchSavIntProperty(savBytes, "BattleStyle", style);
        writeBytes(localSav, savBytes);

        // Step 3: Resolution patch ONLY if not "Default"
        boolean applyResolution = resolution != null && !resolution.equalsIgnoreCase("Default") && resolution.contains("x");
        if (applyResolution) {
            String[] parts = resolution.split("x");
            int w = Integer.parseInt(parts[0].trim());
            int h = Integer.parseInt(parts[1].trim());
            String iniText = new String(gusBytes, StandardCharsets.UTF_8);
            iniText = upsertIniKey(iniText, "ResolutionSizeX", String.valueOf(w));
            iniText = upsertIniKey(iniText, "ResolutionSizeY", String.valueOf(h));
            iniText = upsertIniKey(iniText, "LastUserConfirmedResolutionSizeX", String.valueOf(w));
            iniText = upsertIniKey(iniText, "LastUserConfirmedResolutionSizeY", String.valueOf(h));
            writeBytes(localGus, iniText.getBytes(StandardCharsets.UTF_8));
        }

        // Step 4: Write patched files back to BGMI directory
        if (useShizuku) {
            StringBuilder pushCmd = new StringBuilder();
            pushCmd.append("mkdir -p '").append(targetSav).append("' '").append(targetCfg).append("' && ");
            pushCmd.append("cp -f '").append(localSav.getAbsolutePath()).append("' '").append(targetSav).append("/Active.sav' && ");
            pushCmd.append("chmod 660 '").append(targetSav).append("/Active.sav'");
            if (applyResolution) {
                pushCmd.append(" && cp -f '").append(localGus.getAbsolutePath()).append("' '").append(targetCfg).append("/GameUserSettings.ini'");
                pushCmd.append(" && chmod 660 '").append(targetCfg).append("/GameUserSettings.ini'");
            }
            runShizukuShell(pushCmd.toString());
        } else {
            new File(targetSav).mkdirs();
            copyFile(localSav, new File(targetSav, "Active.sav"));
            if (applyResolution) {
                new File(targetCfg).mkdirs();
                copyFile(localGus, new File(targetCfg, "GameUserSettings.ini"));
            }
        }
    }

    private static void patchSavIntProperty(byte[] data, String propName, int newValue) {
        byte[] key = (propName + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] typeTag = "IntProperty\0".getBytes(StandardCharsets.US_ASCII);

        for (int i = 0; i < data.length - key.length - 32; i++) {
            if (matchesAt(data, i, key)) {
                int searchLimit = Math.min(data.length - typeTag.length - 16, i + key.length + 12);
                for (int j = i + key.length; j < searchLimit; j++) {
                    if (matchesAt(data, j, typeTag)) {
                        int valOffset = j + typeTag.length + 13;
                        if (valOffset + 4 <= data.length) {
                            ByteBuffer bb = ByteBuffer.wrap(data, valOffset, 4).order(ByteOrder.LITTLE_ENDIAN);
                            bb.putInt(newValue);
                        }
                        break;
                    }
                }
            }
        }
    }

    private static boolean matchesAt(byte[] data, int offset, byte[] pattern) {
        for (int k = 0; k < pattern.length; k++) {
            if (data[offset + k] != pattern[k]) return false;
        }
        return true;
    }

    private static String upsertIniKey(String ini, String key, String value) {
        String regex = "(?m)^" + key + "=.*$";
        String replacement = key + "=" + value;
        if (ini.matches("(?s).*" + regex + ".*")) {
            return ini.replaceAll(regex, replacement);
        }
        if (ini.contains("[/Script/Engine.GameUserSettings]")) {
            return ini.replace("[/Script/Engine.GameUserSettings]", "[/Script/Engine.GameUserSettings]\n" + replacement);
        }
        return ini + "\n[/Script/Engine.GameUserSettings]\n" + replacement + "\n";
    }

    private static void runShizukuShell(String command) throws Exception {
        try {
            Method newProc = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            newProc.setAccessible(true);
            Process p = (Process) newProc.invoke(null, new String[]{"sh", "-c", command}, null, null);
            int code = p.waitFor();
            if (code != 0) {
                throw new Exception("Shizuku shell exit code: " + code);
            }
        } catch (java.lang.reflect.InvocationTargetException ite) {
            Throwable cause = ite.getTargetException();
            throw new Exception(cause != null && cause.getMessage() != null ? cause.getMessage() : "Shizuku permission denied or service stopped");
        }
    }

    private static byte[] readAssetBytes(Context ctx, String name) throws Exception {
        try (InputStream is = ctx.getAssets().open(name);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    private static byte[] readFileBytes(File f) throws Exception {
        try (FileInputStream is = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    private static void writeBytes(File f, byte[] data) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        writeBytes(dst, readFileBytes(src));
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }
}