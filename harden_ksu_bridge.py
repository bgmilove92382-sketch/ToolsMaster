# 1. Upgrade runKsuCommand in ModuleEngine.java: auto-remap AxManager plugin paths + concurrent stderr thread
me_path = "app/src/main/java/com/ninjamaxyt/toolsmaster/ModuleEngine.java"
with open(me_path, "r", encoding="utf-8") as f:
    me = f.read()

start_ksu = me.find("    public static class KsuExecOutput {")
end_ksu = me.find("    public static boolean isShizukuReady() {")
assert start_ksu != -1 and end_ksu > start_ksu, "KsuExecOutput block not found in ModuleEngine.java"

new_ksu_block = '''    public static class KsuExecOutput {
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
                    ? "cd \\"" + cwd.replace("\\"", "\\\\\\"") + "\\" 2>/dev/null; " + effectiveCmd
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

'''

me = me[:start_ksu] + new_ksu_block + me[end_ksu:]
with open(me_path, "w", encoding="utf-8") as f:
    f.write(me)
print("1. Upgraded runKsuCommand with AxManager path remapping & concurrent stderr reader!")

# 2. Keep strict file URL isolation (false) in MainActivity.java showWebroot
ma_path = "app/src/main/java/com/ninjamaxyt/toolsmaster/MainActivity.java"
with open(ma_path, "r", encoding="utf-8") as f:
    ma = f.read()

assert "s.setAllowFileAccessFromFileURLs(true);" in ma, "FileURLs anchor not found in MainActivity.java"
ma = ma.replace("s.setAllowFileAccessFromFileURLs(true);", "s.setAllowFileAccessFromFileURLs(false);", 1)
ma = ma.replace("s.setAllowUniversalAccessFromFileURLs(true);", "s.setAllowUniversalAccessFromFileURLs(false);", 1)

with open(ma_path, "w", encoding="utf-8") as f:
    f.write(ma)
print("2. Restored strict false flags for FileURLs/UniversalAccess in MainActivity.java!")
