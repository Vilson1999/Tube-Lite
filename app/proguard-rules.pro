# TubeFlow ProGuard / R8 rules

# Preserve JavaScript interface bridge class & methods called from YouTube WebView
-keep class com.example.webview.TubeFlowJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# Preserve line numbers for clean crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Suppress harmless warnings from optional annotations
-dontwarn kotlin.annotations.**
-dontwarn org.jetbrains.annotations.**
