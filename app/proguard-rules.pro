# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Keep JNI bridge and callbacks invoked from libnucleo_llama.so (GetMethodID/FindClass)
-keep class com.example.engine.LlamaCppNativeBridge {
    *;
}
-keep interface com.example.engine.LlamaCppNativeBridge$TokenCallback {
    void onPrefillProgress(int, int);
    void onTokenBytes(byte[]);
}
-keepclassmembers class * implements com.example.engine.LlamaCppNativeBridge$TokenCallback {
    void onPrefillProgress(int, int);
    void onTokenBytes(byte[]);
}
-keepclassmembers class com.example.engine.GenerationForegroundService {
    *;
}

# OkHttp optional TLS platform providers (prevent R8 missing class failure in release builds)
-dontwarn org.bouncycastle.jsse.BCSSLParameters
-dontwarn org.bouncycastle.jsse.BCSSLSocket
-dontwarn org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
-dontwarn org.conscrypt.Conscrypt$Version
-dontwarn org.conscrypt.Conscrypt
-dontwarn org.conscrypt.ConscryptHostnameVerifier
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE
