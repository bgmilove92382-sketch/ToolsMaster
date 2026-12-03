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
import java.util.HashMap;
import java.util.Map;

import rikka.shizuku.Shizuku;

public class ConfigEngine {

    private static final Map<String, String> RES_QUALITY_MAP = new HashMap<>();
    private static final Map<String, String> RES_CVAR_MAP = new HashMap<>();

    static {
        RES_QUALITY_MAP.put("640x480", "50");
        RES_CVAR_MAP.put("640x480", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=0.60"));

        RES_QUALITY_MAP.put("768x480", "60");
        RES_CVAR_MAP.put("768x480", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=0.65"));

        RES_QUALITY_MAP.put("800x600", "70");
        RES_CVAR_MAP.put("800x600", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=0.70"));

        RES_QUALITY_MAP.put("960x540", "80");
        RES_CVAR_MAP.put("960x540", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=0.75"));

        RES_QUALITY_MAP.put("1024x576", "90");
        RES_CVAR_MAP.put("1024x576", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=0.80"));

        RES_QUALITY_MAP.put("1280x720", "100");
        RES_CVAR_MAP.put("1280x720", "");

        RES_QUALITY_MAP.put("1366x768", "105");
        RES_CVAR_MAP.put("1366x768", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=1.15"));

        RES_QUALITY_MAP.put("1440x810", "110");
        RES_CVAR_MAP.put("1440x810", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=1.30"));

        RES_QUALITY_MAP.put("1600x900", "115");
        RES_CVAR_MAP.put("1600x900", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=1.35"));

        RES_QUALITY_MAP.put("1920x1080", "120");
        RES_CVAR_MAP.put("1920x1080", "+CVars=" + encodeCvar("r.MobileContentScaleFactor=1.40"));
    }

    private static String encodeCvar(String plain) {
        StringBuilder sb = new StringBuilder();
        byte[] bytes = plain.getBytes(StandardCharsets.US_ASCII);
        for (byte b : bytes) {
            sb.append(String.format("%02X", (b ^ 0x79) & 0xFF));
        }
        return sb.toString();
    }

    // aaMode: 0 = Default, 1 = 2x, 2 = 4x
    public static void patchAndApplyLive(Context ctx, String pkg, String resolution, int gfx, int fps, int style, boolean shadowEnable, int aaMode, boolean useShizuku) throws Exception {
        String baseGameDir = Environment.getExternalStorageDirectory().getAbsolutePath()
                + "/Android/data/" + pkg + "/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved";
        String targetCfg = baseGameDir + "/Config/Android";
        String targetSav = baseGameDir + "/SaveGames";

        File workDir = new File(ctx.getCacheDir(), "live_patch");
        deleteRecursive(workDir);
        workDir.mkdirs();

        File localSav = new File(workDir, "Active.sav");
        File localGus = new File(workDir, "GameUserSettings.ini");
        File localUserCustom = new File(workDir, "UserCustom.ini");

        if (useShizuku) {
            String pullCmd = "mkdir -p '" + workDir.getAbsolutePath() + "' && "
                    + "(cp -f '" + targetSav + "/Active.sav' '" + localSav.getAbsolutePath() + "' 2>/dev/null || true) && "
                    + "(cp -f '" + targetCfg + "/GameUserSettings.ini' '" + localGus.getAbsolutePath() + "' 2>/dev/null || true) && "
                    + "(cp -f '" + targetCfg + "/UserCustom.ini' '" + localUserCustom.getAbsolutePath() + "' 2>/dev/null || true) && "
                    + "chmod -R 777 '" + workDir.getAbsolutePath() + "'";
            runShizukuShell(pullCmd);
        } else {
            File extSav = new File(targetSav, "Active.sav");
            File extGus = new File(targetCfg, "GameUserSettings.ini");
            File extUc = new File(targetCfg, "UserCustom.ini");
            if (extSav.exists()) copyFile(extSav, localSav);
            if (extGus.exists()) copyFile(extGus, localGus);
            if (extUc.exists()) copyFile(extUc, localUserCustom);
        }

        byte[] savBytes = localSav.exists() && localSav.length() > 100
                ? readFileBytes(localSav)
                : readAssetBytes(ctx, "Active.sav");

        byte[] gusBytes = localGus.exists() && localGus.length() > 20
                ? readFileBytes(localGus)
                : readAssetBytes(ctx, "GameUserSettings.ini");

        patchSavIntPropertyDynamic(savBytes, "BattleFPS", fps);
        patchSavIntPropertyDynamic(savBytes, "BattleRenderQuality", gfx);
        patchSavIntPropertyDynamic(savBytes, "LobbyRenderQuality", gfx);
        patchSavIntPropertyDynamic(savBytes, "BattleStyle", style);
        patchSavIntPropertyDynamic(savBytes, "BattleRenderStyle", style);
        patchSavIntPropertyDynamic(savBytes, "LobbyRenderStyle", style);
        writeBytes(localSav, savBytes);

        boolean applyResolution = resolution != null && RES_QUALITY_MAP.containsKey(resolution);
        boolean applyAdvance = shadowEnable || aaMode > 0;
        boolean needsIniWrite = applyResolution || applyAdvance;

        if (needsIniWrite) {
            if (applyResolution) {
                String resQuality = RES_QUALITY_MAP.get(resolution);
                String gusText = new String(gusBytes, StandardCharsets.UTF_8);
                gusText = upsertIniKey(gusText, "[ScalabilityGroups]", "sg.ResolutionQuality", resQuality);
                writeBytes(localGus, gusText.getBytes(StandardCharsets.UTF_8));
            }

            // Use existing live UserCustom.ini if present, otherwise clean minimal header (avoid bloated potato asset)
            String ucText = (localUserCustom.exists() && localUserCustom.length() > 10)
                    ? new String(readFileBytes(localUserCustom), StandardCharsets.UTF_8)
                    : "[UserCustom DeviceProfile]\n";

            if (applyResolution) {
                ucText = updateUserCustomResolutionCvar(ucText, RES_CVAR_MAP.get(resolution));
            }
            ucText = updateUserCustomAdvanceCvars(ucText, shadowEnable, aaMode);
            writeBytes(localUserCustom, ucText.getBytes(StandardCharsets.UTF_8));
        }

        if (useShizuku) {
            StringBuilder pushCmd = new StringBuilder();
            pushCmd.append("mkdir -p '").append(targetSav).append("' '").append(targetCfg).append("' && ");
            pushCmd.append("cp -f '").append(localSav.getAbsolutePath()).append("' '").append(targetSav).append("/Active.sav' && ");
            pushCmd.append("chmod 660 '").append(targetSav).append("/Active.sav'");
            if (applyResolution) {
                pushCmd.append(" && cp -f '").append(localGus.getAbsolutePath()).append("' '").append(targetCfg).append("/GameUserSettings.ini'");
                pushCmd.append(" && chmod 660 '").append(targetCfg).append("/GameUserSettings.ini'");
            }
            if (needsIniWrite) {
                pushCmd.append(" && cp -f '").append(localUserCustom.getAbsolutePath()).append("' '").append(targetCfg).append("/UserCustom.ini'");
                pushCmd.append(" && chmod 660 '").append(targetCfg).append("/UserCustom.ini'");
            }
            runShizukuShell(pushCmd.toString());
        } else {
            new File(targetSav).mkdirs();
            copyFile(localSav, new File(targetSav, "Active.sav"));
            if (applyResolution) {
                new File(targetCfg).mkdirs();
                copyFile(localGus, new File(targetCfg, "GameUserSettings.ini"));
            }
            if (needsIniWrite) {
                new File(targetCfg).mkdirs();
                copyFile(localUserCustom, new File(targetCfg, "UserCustom.ini"));
            }
        }
    }

    public static void resetToDefault(String pkg, boolean useShizuku) throws Exception {
        String baseGameDir = Environment.getExternalStorageDirectory().getAbsolutePath()
                + "/Android/data/" + pkg + "/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved";
        String targetCfg = baseGameDir + "/Config/Android";
        String targetSav = baseGameDir + "/SaveGames";

        if (useShizuku) {
            String resetCmd = "rm -f '" + targetSav + "/Active.sav' '"
                    + targetCfg + "/GameUserSettings.ini' '"
                    + targetCfg + "/UserCustom.ini'";
            runShizukuShell(resetCmd);
        } else {
            new File(targetSav, "Active.sav").delete();
            new File(targetCfg, "GameUserSettings.ini").delete();
            new File(targetCfg, "UserCustom.ini").delete();
        }
    }

    private static void patchSavIntPropertyDynamic(byte[] data, String propName, int newValue) {
        byte[] key = (propName + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] typeTag = "IntProperty\0".getBytes(StandardCharsets.US_ASCII);

        for (int i = 0; i < data.length - key.length - 30; i++) {
            if (matchesAt(data, i, key)) {
                int searchLimit = Math.min(data.length - typeTag.length - 15, i + key.length + 12);
                for (int j = i + key.length; j < searchLimit; j++) {
                    if (matchesAt(data, j, typeTag)) {
                        int afterType = j + typeTag.length;
                        if (afterType + 13 <= data.length) {
                            ByteBuffer.wrap(data, afterType + 9, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(newValue);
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

    private static String upsertIniKey(String ini, String section, String key, String value) {
        String regex = "(?m)^" + java.util.regex.Pattern.quote(key) + "=.*$";
        String replacement = key + "=" + value;
        if (ini.matches("(?s).*" + regex + ".*")) {
            return ini.replaceAll(regex, replacement);
        }
        if (ini.contains(section)) {
            return ini.replace(section, section + "\n" + replacement);
        }
        return ini + "\n" + section + "\n" + replacement + "\n";
    }

    private static String updateUserCustomResolutionCvar(String ucText, String newCvarLine) {
        ucText = ucText.replaceAll("(?m)^\\+CVars=0B5734161B10151C3A16170D1C170D2A.*\r?\n?", "");
        if (newCvarLine == null || newCvarLine.isEmpty()) {
            return ucText;
        }
        if (ucText.contains("[UserCustom DeviceProfile]")) {
            return ucText.replace("[UserCustom DeviceProfile]", "[UserCustom DeviceProfile]\n" + newCvarLine);
        }
        return ucText + "\n[UserCustom DeviceProfile]\n" + newCvarLine + "\n";
    }

    private static String updateUserCustomAdvanceCvars(String ucText, boolean shadowEnable, int aaMode) {
        // Remove all previous shadow & MSAA CVars anywhere in UserCustom.ini so nothing overrides them
        String[] prefixes = new String[]{
                encodeCvar("r.UserShadowSwitch="),
                encodeCvar("r.ShadowQuality="),
                encodeCvar("r.UserMSAASetting="),
                encodeCvar("r.UserMSAAValue="),
                encodeCvar("r.MSAACount="),
                encodeCvar("r.MobileMSAA=")
        };
        for (String p : prefixes) {
            ucText = ucText.replaceAll("(?m)^\\+CVars=" + p + ".*\r?\n?", "");
        }

        StringBuilder block = new StringBuilder();
        if (shadowEnable) {
            block.append("+CVars=").append(encodeCvar("r.UserShadowSwitch=1")).append("\n");
            block.append("+CVars=").append(encodeCvar("r.ShadowQuality=2")).append("\n");
        }
        if (aaMode == 1) {
            block.append("+CVars=").append(encodeCvar("r.UserMSAASetting=1")).append("\n");
            block.append("+CVars=").append(encodeCvar("r.UserMSAAValue=2")).append("\n");
            block.append("+CVars=").append(encodeCvar("r.MSAACount=2.0")).append("\n");
            block.append("+CVars=").append(encodeCvar("r.MobileMSAA=2.0")).append("\n");
        } else if (aaMode == 2) {
            block.append("+CVars=").append(encodeCvar("r.UserMSAASetting=1")).append("\n");
            block.append("+CVars=").append(encodeCvar("r.UserMSAAValue=4")).append("\n");
            block.append("+CVars=").append(encodeCvar("r.MSAACount=4.0")).append("\n");
            block.append("+CVars=").append(encodeCvar("r.MobileMSAA=4.0")).append("\n");
        }

        if (block.length() == 0) {
            return ucText;
        }
        if (ucText.contains("[UserCustom DeviceProfile]")) {
            return ucText.replace("[UserCustom DeviceProfile]", "[UserCustom DeviceProfile]\n" + block.toString().trim());
        }
        return ucText + "\n[UserCustom DeviceProfile]\n" + block;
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
