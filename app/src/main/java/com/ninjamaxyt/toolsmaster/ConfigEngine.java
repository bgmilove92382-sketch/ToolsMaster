package com.ninjamaxyt.toolsmaster;

import android.content.Context;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.net.Uri;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import rikka.shizuku.Shizuku;

public class ConfigEngine {

    private static final Map<String, String> RES_QUALITY_MAP = new HashMap<>();
    private static final Map<String, String> RES_SCALE_MAP = new HashMap<>();

    static {
        RES_QUALITY_MAP.put("640x480", "50");
        RES_SCALE_MAP.put("640x480", "0.60");

        RES_QUALITY_MAP.put("768x480", "60");
        RES_SCALE_MAP.put("768x480", "0.65");

        RES_QUALITY_MAP.put("800x600", "70");
        RES_SCALE_MAP.put("800x600", "0.70");

        RES_QUALITY_MAP.put("960x540", "80");
        RES_SCALE_MAP.put("960x540", "0.75");

        RES_QUALITY_MAP.put("1024x576", "90");
        RES_SCALE_MAP.put("1024x576", "0.80");

        RES_QUALITY_MAP.put("1280x720", "100");
        RES_SCALE_MAP.put("1280x720", "1.0");

        RES_QUALITY_MAP.put("1366x768", "105");
        RES_SCALE_MAP.put("1366x768", "1.15");

        RES_QUALITY_MAP.put("1440x810", "110");
        RES_SCALE_MAP.put("1440x810", "1.30");

        RES_QUALITY_MAP.put("1600x900", "115");
        RES_SCALE_MAP.put("1600x900", "1.35");

        RES_QUALITY_MAP.put("1920x1080", "120");
        RES_SCALE_MAP.put("1920x1080", "1.40");
    }

    // aaMode: 0 = Default, 1 = 2x, 2 = 4x
    public static void patchAndApplyLive(Context ctx, String pkg, String resolution, int gfx, int fps, int style, boolean shadowEnable, int aaMode, boolean useShizuku) throws Exception {
        String baseGameDir = Environment.getExternalStorageDirectory().getAbsolutePath()
                + "/Android/data/" + pkg + "/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved";
        String targetCfg = baseGameDir + "/Config/Android";
        String targetSav = baseGameDir + "/SaveGames";

        File workDir = new File(ctx.getExternalCacheDir(), "live_patch");
        deleteRecursive(workDir);
        workDir.mkdirs();

        File localSav = new File(workDir, "Active.sav");
        File localSlotSav = new File(workDir, "SettingConfig_Slot.sav");
        File localGus = new File(workDir, "GameUserSettings.ini");
        File localUserCustom = new File(workDir, "UserCustom.ini");

        if (useShizuku) {
            String pullCmd = "(cp -f '" + targetSav + "/Active.sav' '" + localSav.getAbsolutePath() + "' 2>/dev/null || true); "
                    + "(cp -f '" + targetSav + "/SettingConfig_Slot.sav' '" + localSlotSav.getAbsolutePath() + "' 2>/dev/null || true); "
                    + "(cp -f '" + targetCfg + "/GameUserSettings.ini' '" + localGus.getAbsolutePath() + "' 2>/dev/null || true); "
                    + "(cp -f '" + targetCfg + "/UserCustom.ini' '" + localUserCustom.getAbsolutePath() + "' 2>/dev/null || true)";
            runShizukuShell(pullCmd);
        } else {
            File extSav = new File(targetSav, "Active.sav");
            File extSlotSav = new File(targetSav, "SettingConfig_Slot.sav");
            File extGus = new File(targetCfg, "GameUserSettings.ini");
            File extUc = new File(targetCfg, "UserCustom.ini");
            if (extSav.exists()) copyFile(extSav, localSav);
            if (extSlotSav.exists()) copyFile(extSlotSav, localSlotSav);
            if (extGus.exists()) copyFile(extGus, localGus);
            if (extUc.exists()) copyFile(extUc, localUserCustom);
        }

        byte[] savBytes = localSav.exists() && localSav.length() > 100
                ? readFileBytes(localSav)
                : readAssetBytes(ctx, "Active.sav");

        patchAllSavProperties(savBytes, gfx, fps, style);
        writeBytes(localSav, savBytes);

        // Also sync SettingConfig_Slot.sav so BGMI doesn't revert from slot backup on launch
        byte[] slotBytes = localSlotSav.exists() && localSlotSav.length() > 100
                ? readFileBytes(localSlotSav)
                : savBytes.clone();
        patchAllSavProperties(slotBytes, gfx, fps, style);
        writeBytes(localSlotSav, slotBytes);

        byte[] gusBytes = localGus.exists() && localGus.length() > 20
                ? readFileBytes(localGus)
                : readAssetBytes(ctx, "GameUserSettings.ini");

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

            String ucText = (localUserCustom.exists() && localUserCustom.length() > 10)
                    ? new String(readFileBytes(localUserCustom), StandardCharsets.UTF_8)
                    : "[UserCustom DeviceProfile]\n\n[BackUp DeviceProfile]\n";

            if (applyResolution) {
                String scale = RES_SCALE_MAP.get(resolution);
                ucText = upsertInBothProfiles(ucText, "r.MobileContentScaleFactor", scale);
            }

            if (shadowEnable) {
                ucText = upsertInBothProfiles(ucText, "r.UserShadowSwitch", "1");
                ucText = upsertInBothProfiles(ucText, "r.ShadowQuality", "1");
                ucText = upsertInBothProfiles(ucText, "r.Shadow.MaxCSMResolution", "1024");
                ucText = upsertInBothProfiles(ucText, "r.Shadow.CSM.MaxMobileCascades", "2");
                ucText = upsertInBothProfiles(ucText, "r.Shadow.DistanceScale", "0.5");
                ucText = upsertInBothProfiles(ucText, "r.Mobile.DynamicObjectShadow", "1");
            }

            if (aaMode == 1) {
                ucText = upsertInBothProfiles(ucText, "r.UserMSAASetting", "1");
                ucText = upsertInBothProfiles(ucText, "r.UserMSAAValue", "2");
                ucText = upsertInBothProfiles(ucText, "r.DefaultFeature.AntiAliasing", "3.0");
                ucText = upsertInBothProfiles(ucText, "r.MobileMSAA", "2.0");
                ucText = upsertInBothProfiles(ucText, "r.MSAACount", "2.0");
            } else if (aaMode == 2) {
                ucText = upsertInBothProfiles(ucText, "r.UserMSAASetting", "1");
                ucText = upsertInBothProfiles(ucText, "r.UserMSAAValue", "4");
                ucText = upsertInBothProfiles(ucText, "r.DefaultFeature.AntiAliasing", "3.0");
                ucText = upsertInBothProfiles(ucText, "r.MobileMSAA", "2.0");
                ucText = upsertInBothProfiles(ucText, "r.MSAACount", "4.0");
            }

            writeBytes(localUserCustom, ucText.getBytes(StandardCharsets.UTF_8));
        }

        if (useShizuku) {
            StringBuilder pushCmd = new StringBuilder();
            pushCmd.append("mkdir -p '").append(targetSav).append("' '").append(targetCfg).append("' && ");
            pushCmd.append("cp -f '").append(localSav.getAbsolutePath()).append("' '").append(targetSav).append("/Active.sav' && ");
            pushCmd.append("cp -f '").append(localSlotSav.getAbsolutePath()).append("' '").append(targetSav).append("/SettingConfig_Slot.sav' && ");
            pushCmd.append("chmod 660 '").append(targetSav).append("/Active.sav' '").append(targetSav).append("/SettingConfig_Slot.sav'");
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
            copyFile(localSlotSav, new File(targetSav, "SettingConfig_Slot.sav"));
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

    private static void patchAllSavProperties(byte[] data, int gfx, int fps, int style) {
        patchSavIntPropertyDynamic(data, "BattleFPS", fps);
        patchSavIntPropertyDynamic(data, "BattleRenderQuality", gfx);
        patchSavIntPropertyDynamic(data, "LobbyRenderQuality", gfx);
        patchSavIntPropertyDynamic(data, "ManorRenderQuality", gfx);
        patchSavIntPropertyDynamic(data, "MainCityRenderQuality", gfx);
        patchSavIntPropertyDynamic(data, "BattleStyle", style);
        patchSavIntPropertyDynamic(data, "BattleRenderStyle", style);
        patchSavIntPropertyDynamic(data, "LobbyRenderStyle", style);
    }

    private static String upsertInBothProfiles(String ucText, String key, String value) {
        // Remove any hex-encoded duplicate CVars for this key so plain lines take effect cleanly
        String encodedPrefix = encodeCvar(key + "=");
        ucText = ucText.replaceAll("(?m)^\\+CVars=" + encodedPrefix + ".*\\r?\\n?", "");

        // Remove all existing plain occurrences across both [UserCustom DeviceProfile] and [BackUp DeviceProfile]
        String plainRegex = "(?m)^" + java.util.regex.Pattern.quote(key) + "=.*\\r?\\n?";
        ucText = ucText.replaceAll(plainRegex, "");

        String line = key + "=" + value;
        if (ucText.contains("[UserCustom DeviceProfile]")) {
            ucText = ucText.replace("[UserCustom DeviceProfile]", "[UserCustom DeviceProfile]\n" + line);
        } else {
            ucText = "[UserCustom DeviceProfile]\n" + line + "\n" + ucText;
        }

        if (ucText.contains("[BackUp DeviceProfile]")) {
            ucText = ucText.replace("[BackUp DeviceProfile]", "[BackUp DeviceProfile]\n" + line);
        }
        return ucText;
    }

    private static String encodeCvar(String plain) {
        StringBuilder sb = new StringBuilder();
        byte[] bytes = plain.getBytes(StandardCharsets.US_ASCII);
        for (byte b : bytes) {
            sb.append(String.format("%02X", (b ^ 0x79) & 0xFF));
        }
        return sb.toString();
    }

    public static String extractVersionTag(String text) {
        if (text == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+\\.\\d+)").matcher(text);
        return m.find() ? m.group(1) : "";
    }

    public static String deployAirExclusiveZip(Context ctx, String pkg, Uri zipUri, boolean useShizuku) throws Exception {
        if (zipUri == null) {
            throw new Exception("Using built-in/default graphics profile.");
        }

        File workDir = new File(ctx.getExternalCacheDir(), "air_exclusive_work");
        deleteRecursive(workDir);
        workDir.mkdirs();

        File localZip = new File(workDir, "selected_pack.zip");
        try (InputStream in = ctx.getContentResolver().openInputStream(zipUri);
             FileOutputStream out = new FileOutputStream(localZip)) {
            if (in == null) throw new Exception("Unable to read selected ZIP file.");
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }

        File extractDir = new File(workDir, "extracted");
        extractDir.mkdirs();

        File foundPak = null;
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(localZip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String cleanName = entry.getName().replace("\\", "/");
                File outFile = new File(extractDir, cleanName);
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();

                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    byte[] buf = new byte[4096];
                    int len;
                    while ((len = zis.read(buf)) > 0) fos.write(buf, 0, len);
                }

                if (cleanName.toLowerCase().endsWith(".pak") && foundPak == null) {
                    foundPak = outFile;
                }
                zis.closeEntry();
            }
        }

        if (foundPak == null || !foundPak.exists()) {
            throw new Exception("No .pak file found inside the selected ZIP.");
        }

        String pufferTempDir = Environment.getExternalStorageDirectory().getAbsolutePath()
                + "/Android/data/" + pkg + "/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved/Paks/puffer_temp";
        File targetPak = new File(pufferTempDir, foundPak.getName());

        if (useShizuku) {
            String cmd = "mkdir -p '" + pufferTempDir + "' && cp -f '" + foundPak.getAbsolutePath() + "' '" + targetPak.getAbsolutePath() + "' && (chmod 660 '" + targetPak.getAbsolutePath() + "' 2>/dev/null || true)";
            runShizukuShell(cmd);
        } else {
            new File(pufferTempDir).mkdirs();
            copyFile(foundPak, targetPak);
        }

        return foundPak.getName();
    }

    public static void resetToDefault(String pkg, boolean useShizuku) throws Exception {
        String baseGameDir = Environment.getExternalStorageDirectory().getAbsolutePath()
                + "/Android/data/" + pkg + "/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved";
        String targetCfg = baseGameDir + "/Config/Android";
        String targetSav = baseGameDir + "/SaveGames";

        String pufferTempDir = baseGameDir + "/Paks/puffer_temp";
        if (useShizuku) {
            String resetCmd = "rm -f '" + targetSav + "/Active.sav' '"
                    + targetSav + "/SettingConfig_Slot.sav' '"
                    + targetCfg + "/GameUserSettings.ini' '"
                    + targetCfg + "/UserCustom.ini' '"
                    + pufferTempDir + "/core_patch_'*.pak";
            runShizukuShell(resetCmd);
        } else {
            new File(targetSav, "Active.sav").delete();
            new File(targetSav, "SettingConfig_Slot.sav").delete();
            new File(targetCfg, "GameUserSettings.ini").delete();
            new File(targetCfg, "UserCustom.ini").delete();
            File pDir = new File(pufferTempDir);
            if (pDir.exists() && pDir.isDirectory()) {
                File[] files = pDir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f.getName().startsWith("core_patch_") && f.getName().endsWith(".pak")) {
                            f.delete();
                        }
                    }
                }
            }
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

    public static void setGamingBoost(String pkg, boolean enable) throws Exception {
        if (enable) {
            String cmd = "cmd game mode performance " + pkg + " 2>/dev/null || true; "
                    + "cmd power set-fixed-performance-mode-enabled true 2>/dev/null || true; "
                    + "settings put global window_animation_scale 0.5; "
                    + "settings put global transition_animation_scale 0.5; "
                    + "settings put global animator_duration_scale 0.5; "
                    + "pm trim-caches 999G 2>/dev/null || true; "
                    + "cmd package compile -m speed-profile -f " + pkg + " >/dev/null 2>&1 &";
            runShizukuShell(cmd);
        } else {
            String cmd = "cmd game mode standard " + pkg + " 2>/dev/null || true; "
                    + "cmd power set-fixed-performance-mode-enabled false 2>/dev/null || true; "
                    + "settings put global window_animation_scale 1.0; "
                    + "settings put global transition_animation_scale 1.0; "
                    + "settings put global animator_duration_scale 1.0;";
            runShizukuShell(cmd);
        }
    }

    public static int applyAppBatteryMode(java.util.List<String> packages, String mode) throws Exception {
        if (packages == null || packages.isEmpty()) return 0;
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String pkg : packages) {
            if (pkg == null || pkg.trim().isEmpty()) continue;
            String safePkg = pkg.trim().replaceAll("[^a-zA-Z0-9._]", "");
            if (safePkg.isEmpty()) continue;
            if ("unrestricted".equals(mode)) {
                sb.append("cmd appops set ").append(safePkg).append(" RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true; ");
                sb.append("am set-standby-bucket ").append(safePkg).append(" active 2>/dev/null || true; ");
                sb.append("dumpsys deviceidle whitelist +").append(safePkg).append(" >/dev/null 2>&1 || true; ");
            } else if ("restricted".equals(mode)) {
                sb.append("cmd appops set ").append(safePkg).append(" RUN_ANY_IN_BACKGROUND ignore 2>/dev/null || true; ");
                sb.append("am set-standby-bucket ").append(safePkg).append(" restricted 2>/dev/null || true; ");
                sb.append("dumpsys deviceidle whitelist -").append(safePkg).append(" >/dev/null 2>&1 || true; ");
            } else {
                sb.append("cmd appops set ").append(safePkg).append(" RUN_ANY_IN_BACKGROUND default 2>/dev/null || true; ");
                sb.append("am set-standby-bucket ").append(safePkg).append(" working_set 2>/dev/null || true; ");
                sb.append("dumpsys deviceidle whitelist -").append(safePkg).append(" >/dev/null 2>&1 || true; ");
            }
            count++;
        }
        if (sb.length() > 0) {
            runShizukuShell(sb.toString());
        }
        return count;
    }

    public static String applyTuningProfile(String profile) throws Exception {
        if ("gaming".equals(profile)) {
            String cmd = "settings put secure long_press_timeout 250; "
                    + "settings put secure multi_press_timeout 250; "
                    + "settings put global window_animation_scale 0.5; "
                    + "settings put global transition_animation_scale 0.5; "
                    + "settings put global animator_duration_scale 0.5; "
                    + "settings put global disable_window_blurs 1 2>/dev/null || true; "
                    + "settings put global low_power 0; "
                    + "cmd power set-adaptive-power-saver-enabled false 2>/dev/null || true; "
                    + "sm fstrim 2>/dev/null || true; ";
            runShizukuShell(cmd);
            return "Gaming Profile Applied: 250ms Touch + 0.5x UI + Blur Off + Adaptive Saver Off + fstrim";
        } else if ("smooth".equals(profile)) {
            String cmd = "settings put secure long_press_timeout 250; "
                    + "settings put secure multi_press_timeout 250; "
                    + "settings put global window_animation_scale 0.5; "
                    + "settings put global transition_animation_scale 0.5; "
                    + "settings put global animator_duration_scale 0.5; "
                    + "settings put global disable_window_blurs 1 2>/dev/null || true; ";
            runShizukuShell(cmd);
            return "Smooth Profile Applied: 0.5x Animations + 250ms Touch + Blur Off";
        } else {
            String cmd = "settings put secure long_press_timeout 400; "
                    + "settings put secure multi_press_timeout 300; "
                    + "settings put global window_animation_scale 1.0; "
                    + "settings put global transition_animation_scale 1.0; "
                    + "settings put global animator_duration_scale 1.0; "
                    + "settings put global disable_window_blurs 0 2>/dev/null || true; "
                    + "cmd power set-adaptive-power-saver-enabled true 2>/dev/null || true; ";
            runShizukuShell(cmd);
            return "Reverted All System Tweaks to Default";
        }
    }

    public static String applyResolutionPreset(String preset, int nativeW, int nativeH, int nativeDpi) throws Exception {
        if ("native".equals(preset)) {
            runShizukuShell("wm size reset; wm density reset;");
            return "wm size reset && wm density reset -> Native Restored";
        }
        int w = nativeW > 0 ? nativeW : 1080;
        int h = nativeH > 0 ? nativeH : 2400;
        int dpi = nativeDpi > 0 ? nativeDpi : 440;
        int targetW = w;
        int targetH = h;
        int targetDpi = dpi;
        if ("85".equals(preset)) {
            targetW = Math.round((w * 0.85f) / 2f) * 2;
            targetH = Math.round((h * 0.85f) / 2f) * 2;
            targetDpi = Math.round(dpi * 0.85f);
        } else if ("75".equals(preset)) {
            targetW = Math.round((w * 0.75f) / 2f) * 2;
            targetH = Math.round((h * 0.75f) / 2f) * 2;
            targetDpi = Math.round(dpi * 0.75f);
        } else if ("ipad".equals(preset)) {
            targetW = 1080;
            targetH = 1920;
            targetDpi = dpi;
        }
        String cmd = "wm size " + targetW + "x" + targetH + "; wm density " + targetDpi + ";";
        runShizukuShell(cmd);
        return cmd;
    }

    public static String compileGameShaders(String pkg) throws Exception {
        String safePkg = pkg.trim().replaceAll("[^a-zA-Z0-9._]", "");
        String cmd = "cmd game mode performance " + safePkg + " 2>/dev/null || true; "
                + "cmd game set --mode 2 " + safePkg + " 2>/dev/null || true; "
                + "cmd package compile -m speed-profile -f " + safePkg + ";";
        runShizukuShell(cmd);
        return "cmd game mode performance + dexopt speed-profile completed for " + safePkg;
    }

    private static void runShizukuShell(String command) throws Exception {
        try {
            Method newProc = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            newProc.setAccessible(true);
            Process p = (Process) newProc.invoke(null, new String[]{"sh", "-c", command + " 2>&1"}, null, null);
            StringBuilder out = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    out.append(line).append('\n');
                }
            }
            int code = p.waitFor();
            if (code != 0) {
                throw new Exception("exit " + code + ": " + out.toString().trim());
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
