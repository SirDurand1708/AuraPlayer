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
# Preserve line number information for crash logs while stripping real source filenames
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Strip verbose, debug, and info logs in release builds (prevents leaking runtime details)
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep model classes used with JSON serialization
-keep class com.amurayada.music.data.model.** { *; }
-keep class com.amurayada.music.model.** { *; }

# jaudiotagger - reflection readers/writers + ignore missing Java AWT/ImageIO classes (not available on Android)
-keep class org.jaudiotagger.** { *; }
-dontwarn org.jaudiotagger.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**

# NewPipeExtractor and Rhino - keep JS engine & ignore missing Java desktop classes
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.mozilla.javascript.**
-dontwarn org.jsoup.**
-dontwarn com.grack.nanojson.**
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter { *; }
-keep class com.grack.nanojson.** { *; }
-keep class org.schabi.newpipe.extractor.** { *; }
-keep interface org.schabi.newpipe.extractor.** { *; }

# Attributes essential for libraries using reflection/generics
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes InnerClasses
-keepattributes EnclosingMethod

# Keep YouTube search filter enum & metadata (Fixes Filter Buttons)
-keep class com.amurayada.music.data.youtube.SearchFilter { *; }
-keep class com.amurayada.music.data.youtube.SearchFilter$* { *; }
-keepclassmembers enum com.amurayada.music.data.youtube.SearchFilter {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# youtubedl-android (yt-dlp + FFmpeg + Aria2c + Commons Compress + Jackson)
-keep class com.yausername.** { *; }
-keep class io.github.junkfood02.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.yausername.**
-dontwarn org.apache.commons.**
-dontwarn com.fasterxml.jackson.**

# Gson serialization models & TypeToken
-keep,allowobfuscation class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class * extends com.google.gson.reflect.TypeToken { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
    @com.google.gson.annotations.Expose <fields>;
}
# Room entities & database (DAOs use generated rules)
-keep class com.amurayada.music.data.database.DownloadEntity { *; }
-keep class com.amurayada.music.data.database.DownloadQueueEntity { *; }
-keep class com.amurayada.music.data.database.DownloadDatabase { *; }

# Security Crypto (EncryptedSharedPreferences) - Critical for Release builds
-keep class androidx.security.crypto.** { *; }
-keep class com.google.crypto.tink.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.api.client.**
-dontwarn org.joda.time.**
-dontwarn javax.annotation.**

# OkHttp (Network) - consumer ProGuard rules already bundled with OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Hilt ViewModels - preserve class names for multibinding keys under R8 fullMode
-keepnames @dagger.hilt.android.lifecycle.HiltViewModel class * extends androidx.lifecycle.ViewModel