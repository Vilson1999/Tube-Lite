# Son Tube ProGuard / R8 rules

# Preserve JavaScript interface bridge class & methods called from YouTube WebView
-keep class com.example.webview.TubeFlowJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# Aggressive shrinking & class repackaging for minimal DEX size
-allowaccessmodification
-repackageclasses

# Strip verbose/debug/info/warn Log calls & strings from release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static boolean isLoggable(java.lang.String, int);
}

# Suppress harmless warnings from optional annotations
-dontwarn kotlin.annotations.**
-dontwarn org.jetbrains.annotations.**
