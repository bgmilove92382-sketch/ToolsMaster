import os

# 1. Patch ModuleEngine.java safely with assertions, non-fatal service/post-fs hooks, and full rollback
me_path = "app/src/main/java/com/ninjamaxyt/toolsmaster/ModuleEngine.java"
with open(me_path, "r", encoding="utf-8") as f:
    me = f.read()

start_stream = me.find("    public interface LineCallback {")
end_stream = me.find("    public static long dirSize(File f) {")
assert start_stream != -1 and end_stream > start_stream, "Anchor not found in ModuleEngine.java (LineCallback -> dirSize)"

new_stream_methods = '''    public static class ScriptExecResult {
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
        String modPath = moduleDir.getAbsolutePath().replace("\\"", "\\\\\\"");
        String zipPath = (zipFile != null && zipFile.exists())
                ? zipFile.getAbsolutePath().replace("\\"", "\\\\\\"")
                : "";
        String targetPath = scriptFile.getAbsolutePath().replace("\\"", "\\\\\\"");

        StringBuilder sh = new StringBuilder();
        sh.append("#!/system/bin/sh\\n");
        sh.append("ui_print() { echo \\"$1\\"; }\\n");
        sh.append("abort() { echo \\"$1\\"; exit 1; }\\n");
        sh.append("set_perm() { chmod \\"$4\\" \\"$1\\" 2>/dev/null; chown \\"$2:$3\\" \\"$1\\" 2>/dev/null; }\\n");
        sh.append("set_perm_recursive() { chmod -R \\"$5\\" \\"$1\\" 2>/dev/null; chown -R \\"$2:$3\\" \\"$1\\" 2>/dev/null; }\\n");
        sh.append("export AXERON=true\\n");
        sh.append("export AXERONVER=10000\\n");
        sh.append("export KSU=false\\n");
        sh.append("export MAGISK_VER=\\"AxManager\\"\\n");
        sh.append("export MAGISK_VER_CODE=27000\\n");
        sh.append("export BOOTMODE=true\\n");
        sh.append("export MODPATH=\\"").append(modPath).append("\\"\\n");
        sh.append("export MODDIR=\\"").append(modPath).append("\\"\\n");
        sh.append("export ZIPFILE=\\"").append(zipPath).append("\\"\\n");
        sh.append("export TM_RUNTIME=1\\n");
        sh.append("cd \\"$MODPATH\\" 2>/dev/null || true\\n");
        sh.append(". \\"").append(targetPath).append("\\"\\n");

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
        String cmd = "sh \\"" + wrapper.getAbsolutePath() + "\\" 2>&1";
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
                    sb.append(line).append("\\n");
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
                    sb.append(line).append("\\n");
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
        writeInstallLog(ctx, moduleId, "[" + nowStr() + "] action.sh output:\\n" + out + "\\n");
        return out;
    }

'''

me = me[:start_stream] + new_stream_methods + me[end_stream:]

start_inst = me.find("    public static String installPluginStream(")
end_inst = me.find("    public static String installPlugin(")
assert start_inst != -1 and end_inst > start_inst, "Anchor not found in ModuleEngine.java (installPluginStream -> installPlugin)"

new_install_stream = '''    public static String installPluginStream(Context ctx, InspectionResult info, boolean runPostInstallHooks, LineCallback cb) throws Exception {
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
        log.append("[").append(nowStr()).append("] ").append(dispName).append(" by ").append(dispAuthor).append("\\n");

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
                String prop = "id=" + info.id + "\\nname=" + info.name + "\\nversion=" + info.version
                        + "\\nversionCode=1\\nauthor=Local\\ndescription=Shell script plugin\\nmode=nonroot\\n";
                writeUtf8(new File(tempExtract, "module.prop"), prop);
            } else {
                String canonicalRoot = tempExtract.getCanonicalPath() + File.separator;
                try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(info.stagedZip)))) {
                    ZipEntry ze;
                    while ((ze = zis.getNextEntry()) != null) {
                        String name = ze.getName().replace('\\\\', '/');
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
                log.append(rCust.output).append("\\n");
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
                    log.append(rPost.output).append("\\n");
                    if (rPost.exitCode != 0) {
                        String warn = "[warn] post-fs-data.sh exited with " + rPost.exitCode;
                        log.append(warn).append("\\n");
                        if (cb != null) cb.onLine(warn);
                    }
                }
                File serviceSh = new File(targetDir, "service.sh");
                if (serviceSh.exists()) {
                    if (cb != null) cb.onLine("- Running service.sh");
                    ScriptExecResult rSvc = executePluginScriptDetailed(ctx, targetDir, serviceSh, info.stagedZip, cb);
                    log.append(rSvc.output).append("\\n");
                    if (rSvc.exitCode != 0) {
                        String warn = "[warn] service.sh exited with " + rSvc.exitCode;
                        log.append(warn).append("\\n");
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
            writeInstallLog(ctx, info.id != null ? info.id : "failed", log.toString() + "\\nFAILED: " + e.getMessage());
            throw e;
        }
    }

'''

me = me[:start_inst] + new_install_stream + me[end_inst:]
with open(me_path, "w", encoding="utf-8") as f:
    f.write(me)
print("1. ModuleEngine.java patched & verified!")

# 2. Patch MainActivity.java with strict anchor check
ma_path = "app/src/main/java/com/ninjamaxyt/toolsmaster/MainActivity.java"
with open(ma_path, "r", encoding="utf-8") as f:
    ma = f.read()

old_catch = '''                } catch (Throwable t) {
                    final String msg = escJs(String.valueOf(t.getMessage()));
                    runOnUiThread(() -> {
                        pushModuleStatus("Install failed", msg);
                        runJs("window.tmTermAppend && window.tmTermAppend('ERROR: " + msg + "'); window.tmTermDone && window.tmTermDone(false);");
                    });
                }'''

new_catch = '''                } catch (Throwable t) {
                    final String msg = escJs(String.valueOf(t.getMessage()));
                    runOnUiThread(() -> {
                        pushModuleStatus("Install failed", msg);
                        runJs("window.tmTermAppend && window.tmTermAppend('! " + msg + "'); window.tmTermDone && window.tmTermDone(false);");
                    });
                }'''

assert old_catch in ma, "Anchor not found in MainActivity.java (old_catch)"
ma = ma.replace(old_catch, new_catch, 1)
with open(ma_path, "w", encoding="utf-8") as f:
    f.write(ma)
print("2. MainActivity.java patched & verified!")

# 3. Patch index.html terminal CSS for horizontal scroll (no line-wrap) with strict anchor checks
html_path = "app/src/main/assets/index.html"
with open(html_path, "r", encoding="utf-8") as f:
    html = f.read()

old_body_style = 'id="axTermBody" style="flex:1;overflow-y:auto;padding:12px 14px;font-family:monospace;font-size:11.5px;line-height:1.55;color:#0f172a;background:#f8fafc;"'
new_body_style = 'id="axTermBody" style="flex:1;overflow:auto;padding:12px 14px;font-family:monospace;font-size:11px;line-height:1.45;color:#0f172a;background:#f8fafc;"'
assert old_body_style in html, "Anchor not found in index.html (axTermBody)"
html = html.replace(old_body_style, new_body_style, 1)

old_span_style = '<span style="flex:1;white-space:pre-wrap;word-break:break-word;">${esc(line)}</span>'
new_span_style = '<span style="white-space:pre;">${esc(line)}</span>'
assert old_span_style in html, "Anchor not found in index.html (span wrap style)"
html = html.replace(old_span_style, new_span_style, 1)

html = html.replace('    window.tmTermAppend("Initializing Shizuku non-root runtime...");\n', '')

with open(html_path, "w", encoding="utf-8") as f:
    f.write(html)
print("3. index.html patched & verified!")
