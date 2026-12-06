# JavaScript bridge (WebView calls these by name)
-keepclassmembers class com.ninjamaxyt.toolsmaster.MainActivity$NativeBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# Shizuku: newProcess() is called through reflection in ConfigEngine/ModuleEngine
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
