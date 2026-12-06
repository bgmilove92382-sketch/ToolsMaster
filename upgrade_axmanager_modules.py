import re

# 1. Upgrade ModuleEngine.java with real-time line-by-line streaming callback + sizeBytes + isPreV11 fix
me_path = "app/src/main/java/com/ninjamaxyt/toolsmaster/ModuleEngine.java"
with open(me_path, "r", encoding="utf-8") as f:
    me = f.read()

me = me.replace("if (Shizuku.isPreV11()) return true;", "if (Shizuku.isPreV11()) return false;")

stream_interface = '''    public interface LineCallback {
        void onLine(String line);
    }

    public static String executePluginScriptStream(Context ctx, File moduleDir, File scriptFile, LineCallback cb) throws Exception {
        if (!scriptFile.exists()) {
            throw new Exception("Script not found: " + scriptFile.getName());
        }
        String cmd = "MODDIR=\\"" + moduleDir.getAbsolutePath() + "\\" TM_RUNTIME=1 sh \\"" + scriptFile.getAbsolutePath() + "\\" 2>&1";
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
            if (cb != null) cb.onLine("[exit " + code + "]");
            return sb.toString().trim();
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
            if (cb != null) cb.onLine("[exit " + code + "]");
            return sb.toString().trim();
        }
    }

    public static String runActionStream(Context ctx, String moduleId, LineCallback cb) throws Exception {
        File modDir = new File(getBaseDir(ctx), "plugins/installed/" + safeId(moduleId));
        File action = new File(modDir, "action.sh");
        if (!action.exists()) throw new Exception("This module has no action.sh script.");
        String out = executePluginScriptStream(ctx, modDir, action, cb);
        writeInstallLog(ctx, moduleId, "[" + nowStr() + "] action.sh output:\\n" + out + "\\n");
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
'''

if "interface LineCallback" not in me:
    me = me.replace("    public static String executePluginScript(", stream_interface + "\n    public static String executePluginScript(", 1)

# Add sizeBytes into getInstalledModulesJson
me = me.replace(
    'JSONObject o = new JSONObject();',
    'JSONObject o = new JSONObject();\n                        o.put("sizeBytes", dirSize(d));'
)
me = me.replace(
    'arr.put(new JSONObject(readUtf8(stFile)));',
    'JSONObject existing = new JSONObject(readUtf8(stFile));\n                        existing.put("sizeBytes", dirSize(d));\n                        arr.put(existing);'
)

with open(me_path, "w", encoding="utf-8") as f:
    f.write(me)
print("1. Upgraded ModuleEngine.java with live stream execution & sizeBytes")

# 2. Update MainActivity.java runInstalledModule to stream live lines to WebView terminal overlay
ma_path = "app/src/main/java/com/ninjamaxyt/toolsmaster/MainActivity.java"
with open(ma_path, "r", encoding="utf-8") as f:
    ma = f.read()

old_run_mod = r'@JavascriptInterface\s+public void runInstalledModule\(final String id\) \{.*?\n        \}'
new_run_mod = '''@JavascriptInterface
        public void runInstalledModule(final String id) {
            runOnUiThread(() -> {
                pushModuleStatus("Running action…", id);
                runJs("window.tmTermOpen && window.tmTermOpen('Action · " + id.replace("'", "") + "');");
            });
            worker.execute(() -> {
                try {
                    final String out = ModuleEngine.runActionStream(MainActivity.this, id, line -> {
                        final String escLine = line.replace("\\\\", "\\\\\\\\").replace("'", "\\\\'").replace("\\n", " ").replace("\\r", "");
                        runOnUiThread(() -> runJs("window.tmTermAppend && window.tmTermAppend('" + escLine + "');"));
                    });
                    runOnUiThread(() -> {
                        pushModuleStatus("Action finished", id);
                        runJs("window.tmTermDone && window.tmTermDone(true);");
                    });
                } catch (Throwable t) {
                    final String msg = String.valueOf(t.getMessage()).replace("\\\\", "\\\\\\\\").replace("'", "\\\\'").replace("\\n", " ");
                    runOnUiThread(() -> {
                        pushModuleStatus("Action failed", msg);
                        runJs("window.tmTermAppend && window.tmTermAppend('ERROR: " + msg + "'); window.tmTermDone && window.tmTermDone(false);");
                    });
                }
            });
        }'''

ma, ma_cnt = re.subn(old_run_mod, new_run_mod, ma, count=1, flags=re.DOTALL)
with open(ma_path, "w", encoding="utf-8") as f:
    f.write(ma)
print("2. Updated MainActivity.java live action streaming count:", ma_cnt)

# 3. Upgrade index.html Modules UI to AxManager style (Search + Expandable Cards + Live Terminal Overlay + Floating +)
html_path = "app/src/main/assets/index.html"
with open(html_path, "r", encoding="utf-8") as f:
    html = f.read()

old_mod_sec = r'<section class="page" id="page-modules">.*?</section>'
new_mod_sec = '''<section class="page" id="page-modules" style="padding-bottom:84px;">
 <div class="section-head">
  <div><h2>Modules</h2><p>AxManager-style non-root plugin runtime</p></div>
  <span class="tag">SHIZUKU</span>
 </div>

 <div class="card" style="padding:10px 12px;margin-bottom:10px;display:flex;align-items:center;gap:8px;">
  <span style="font-size:15px;color:#64748b;">🔍</span>
  <input id="moduleSearchInput" type="text" placeholder="Search installed modules..." oninput="window.filterModulesList(this.value)" style="border:none;outline:none;width:100%;font-size:13px;background:transparent;color:#0f172a;">
 </div>

 <div id="selectedModule" style="font-size:11.5px;color:#64748b;margin:0 4px 8px 4px;" aria-live="polite">Tap + to import .zip or .sh module</div>
 <input type="file" id="moduleFile" accept=".zip,.sh,.jar,.apk" hidden>

 <div id="installedModulesHost"></div>

 <button type="button" id="installModule" title="Install Module" style="position:fixed;right:18px;bottom:78px;width:54px;height:54px;border-radius:18px;border:none;background:#2563eb;color:#fff;font-size:26px;font-weight:700;box-shadow:0 10px 24px rgba(37,99,235,0.38);cursor:pointer;z-index:40;display:flex;align-items:center;justify-content:center;">＋</button>

 <div id="axTerminalModal" style="display:none;position:fixed;inset:0;background:rgba(15,23,42,0.72);z-index:9999;align-items:flex-end;justify-content:center;padding:12px;">
  <div style="width:100%;max-width:520px;background:#0b1220;color:#e2e8f0;border-radius:18px;border:1px solid #1e293b;overflow:hidden;box-shadow:0 20px 45px rgba(0,0,0,0.45);">
   <div style="padding:12px 14px;background:#111827;border-bottom:1px solid #1e293b;display:flex;align-items:center;justify-content:space-between;">
    <div>
     <div id="axTermTitle" style="font-size:13px;font-weight:800;color:#f8fafc;">Executing Module...</div>
     <div id="axTermSub" style="font-size:11px;color:#38bdf8;">Running via Shizuku shell...</div>
    </div>
    <span id="axTermBadge" style="font-size:10px;font-weight:800;padding:3px 8px;border-radius:999px;background:#1d4ed8;color:#fff;">LIVE</span>
   </div>
   <pre id="axTermBody" style="margin:0;padding:12px 14px;height:260px;overflow-y:auto;font-family:monospace;font-size:11.5px;line-height:1.55;color:#cbd5e1;white-space:pre-wrap;word-break:break-word;"></pre>
   <div style="padding:10px 14px;background:#111827;border-top:1px solid #1e293b;display:flex;gap:8px;justify-content:flex-end;">
    <button type="button" onclick="window.tmTermCopy()" style="padding:7px 12px;border-radius:10px;border:1px solid #334155;background:#1e293b;color:#e2e8f0;font-size:12px;font-weight:700;cursor:pointer;">Copy Log</button>
    <button type="button" onclick="window.tmTermClose()" style="padding:7px 14px;border-radius:10px;border:none;background:#2563eb;color:#fff;font-size:12px;font-weight:700;cursor:pointer;">Close</button>
   </div>
  </div>
 </div>
</section>'''

html, sec_cnt = re.subn(old_mod_sec, new_mod_sec, html, count=1, flags=re.DOTALL)

old_render_js = r'window\.renderInstalledModules = function\(jsonStr\)\{.*?\n  \};'
new_render_js = '''window._allModulesCache = [];
  window._expandedModId = null;

  function fmtBytes(b){
    b = Number(b || 0);
    if (!b) return "";
    if (b >= 1048576) return (b / 1048576).toFixed(2) + " MB";
    if (b >= 1024) return (b / 1024).toFixed(1) + " KB";
    return b + " B";
  }

  window.tmTermOpen = function(title){
    const m = document.getElementById("axTerminalModal");
    const t = document.getElementById("axTermTitle");
    const s = document.getElementById("axTermSub");
    const b = document.getElementById("axTermBadge");
    const body = document.getElementById("axTermBody");
    if (t) t.textContent = title || "Running Module";
    if (s) s.textContent = "Streaming shell commands...";
    if (b) { b.textContent = "RUNNING"; b.style.background = "#1d4ed8"; }
    if (body) body.textContent = "$ initializing module runtime...\\n";
    if (m) m.style.display = "flex";
  };

  window.tmTermAppend = function(line){
    const body = document.getElementById("axTermBody");
    if (!body) return;
    body.textContent += line + "\\n";
    body.scrollTop = body.scrollHeight;
  };

  window.tmTermDone = function(ok){
    const s = document.getElementById("axTermSub");
    const b = document.getElementById("axTermBadge");
    if (s) s.textContent = ok ? "Completed successfully" : "Finished with errors";
    if (b) {
      b.textContent = ok ? "DONE" : "ERROR";
      b.style.background = ok ? "#15803d" : "#b91c1c";
    }
  };

  window.tmTermClose = function(){
    const m = document.getElementById("axTerminalModal");
    if (m) m.style.display = "none";
  };

  window.tmTermCopy = function(){
    const body = document.getElementById("axTermBody");
    if (!body) return;
    if (navigator.clipboard) navigator.clipboard.writeText(body.textContent);
    toast("Command log copied!");
  };

  window.toggleModCardExpand = function(id){
    window._expandedModId = (window._expandedModId === id) ? null : id;
    window.renderInstalledModules(window._allModulesCache);
  };

  window.filterModulesList = function(q){
    window.renderInstalledModules(window._allModulesCache, q);
  };

  window.renderInstalledModules = function(jsonStr, query){
    let list = [];
    try { list = typeof jsonStr === "string" ? JSON.parse(jsonStr) : jsonStr; } catch(e) {}
    if (Array.isArray(list)) window._allModulesCache = list;
    else list = window._allModulesCache || [];

    const q = (query !== undefined ? query : (document.getElementById("moduleSearchInput")?.value || "")).trim().toLowerCase();
    const filtered = q ? list.filter(m =>
      String(m.name||"").toLowerCase().includes(q) ||
      String(m.id||"").toLowerCase().includes(q) ||
      String(m.author||"").toLowerCase().includes(q) ||
      String(m.description||"").toLowerCase().includes(q)
    ) : list;

    const host = document.getElementById("installedModulesHost");
    if (!host) return;
    if (!filtered.length) {
      host.innerHTML = `<div class="card" style="text-align:center;padding:24px 14px;color:#64748b;font-size:12.5px;">${list.length ? "No matching modules found." : "No modules installed yet. Tap + below to import a ZIP or .sh module."}</div>`;
      return;
    }

    host.innerHTML = filtered.map(m => {
      const sz = fmtBytes(m.sizeBytes);
      const expanded = (window._expandedModId === m.id) || (filtered.length === 1);
      const authorClean = String(m.author || "Unknown").replace(/^by\\s+/i, "");
      const bannerHtml = m.bannerUrl
        ? `<div style="height:86px;border-radius:12px;margin-bottom:10px;background:url('${esc(m.bannerUrl)}') center/cover no-repeat;border:1px solid #e2e8f0;"></div>`
        : "";
      return `
      <div class="card" style="margin-top:10px;padding:13px;border:1px solid ${m.enabled ? '#cbd5e1' : '#e2e8f0'};opacity:${m.enabled ? '1' : '0.82'};">
        ${bannerHtml}
        <div style="display:flex;align-items:flex-start;justify-content:space-between;gap:10px;" onclick="window.toggleModCardExpand('${esc(m.id)}')">
          <div style="flex:1;min-width:0;cursor:pointer;">
            <div style="display:flex;flex-wrap:wrap;gap:5px;margin-bottom:6px;">
              ${sz ? `<span class="tag" style="font-size:10px;background:#f1f5f9;color:#334155;">${esc(sz)}</span>` : ''}
              ${m.hasWebroot ? `<span class="tag ready" style="font-size:10px;">WEBUI</span>` : ''}
              ${m.hasAction ? `<span class="tag" style="font-size:10px;background:#eff6ff;color:#1d4ed8;">ACTION</span>` : ''}
              ${m.hasService ? `<span class="tag" style="font-size:10px;background:#f0fdf4;color:#15803d;">SERVICE</span>` : ''}
            </div>
            <div style="display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
              <strong style="font-size:14.5px;color:#0f172a;">${esc(m.name)}</strong>
              <span style="font-size:11px;font-weight:700;color:#2563eb;">${esc(m.version)}</span>
            </div>
            <div style="font-size:11px;color:#64748b;margin-top:2px;">By ${esc(authorClean)} · <span style="font-family:monospace;">${esc(m.id)}</span></div>
            ${m.description ? `<p style="font-size:12px;color:#334155;margin:6px 0 0 0;line-height:1.45;">${esc(m.description)}</p>` : ''}
          </div>
          <label style="display:flex;align-items:center;padding-top:2px;" onclick="event.stopPropagation()">
            <input class="switch" type="checkbox" ${m.enabled ? 'checked' : ''} onchange="window.tmToggleModule('${esc(m.id)}', this.checked)">
          </label>
        </div>

        ${expanded ? `
        <div style="margin-top:11px;padding-top:10px;border-top:1px solid #f1f5f9;display:flex;align-items:center;justify-content:space-between;gap:6px;flex-wrap:wrap;">
          <div style="display:flex;gap:6px;flex-wrap:wrap;">
            ${m.hasAction ? `<button class="btn soft" style="padding:7px 11px;font-size:12px;" onclick="window.tmRunModule('${esc(m.id)}')">▶ Action</button>` : ''}
            ${m.hasWebroot ? `<button class="btn primary" style="padding:7px 11px;font-size:12px;" onclick="window.tmOpenWebroot('${esc(m.id)}')">🌐 WebUI</button>` : ''}
            <button class="btn ghost" style="padding:7px 10px;font-size:12px;" onclick="window.tmModuleLogs('${esc(m.id)}')">📄 Logs</button>
          </div>
          <button class="btn ghost" style="padding:7px 10px;font-size:12px;color:#dc2626;" onclick="window.tmUninstallModule('${esc(m.id)}')">🗑 Uninstall</button>
        </div>` : ''}
      </div>`;
    }).join("");
  };'''

html, js_cnt = re.subn(old_render_js, new_render_js, html, count=1, flags=re.DOTALL)

# Also open terminal overlay automatically when installing a module
html = html.replace(
    'window.onModuleFilePicked = function(fileName){',
    'window.onModuleFilePicked = function(fileName){\n    window.tmTermOpen("Installing " + fileName);'
)
html = html.replace(
    'window.onModuleInstallStatus = function(statusTitle, detailMsg, modulesJson){',
    'window.onModuleInstallStatus = function(statusTitle, detailMsg, modulesJson){\n    if (detailMsg) { window.tmTermAppend(detailMsg); window.tmTermDone(!/fail|error|unsupported/i.test(statusTitle)); }'
)

with open(html_path, "w", encoding="utf-8") as f:
    f.write(html)
print("3. Upgraded index.html Modules UI section:", sec_cnt, "| render JS:", js_cnt)
