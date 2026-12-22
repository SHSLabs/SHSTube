# NewPipe Extractor: services are looked up by name and Rhino (JavaScript engine used to
# decipher YouTube stream URLs) relies heavily on reflection.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.**

# jsoup / nanojson / protobuf (used by NewPipe)
-keep class com.grack.nanojson.** { *; }
-dontwarn org.jsoup.**
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.protobuf.**

# libtorrent4j JNI names and native-pointer fields must survive shrinking.
-keep class org.libtorrent4j.swig.** { *; }
-keep class com.shslabs.shstube.core.data.NativeFilter { *; }

# OkHttp and coroutines ship consumer R8 rules; retain service-loader providers and atomic fields
# explicitly as well, including in builds that repackage dependency resources.
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler
-keep,allowoptimization class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keep,allowoptimization class kotlinx.coroutines.android.AndroidExceptionPreHandler { *; }
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Media3 constructs optional renderers and modules by name. Manifest services are entry points;
# keep the playback service name stable for session tokens and external media controllers.
-keepnames class com.shslabs.shstube.core.media.PlaybackService
-keep class androidx.media3.** implements androidx.media3.exoplayer.Renderer {
    public <init>(...);
}
-keep class androidx.media3.** implements androidx.media3.exoplayer.source.MediaSource$Factory {
    public <init>(...);
}

# OkHttp optional platform integrations
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# WebView JavaScript bridge used by the browser's video detector
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# yt-dlp Android wrapper (Jackson-mapped models, reflection)
-keep class com.yausername.** { *; }
-keep class org.apache.commons.compress.** { *; }
-dontwarn com.fasterxml.jackson.**
-keep class com.fasterxml.jackson.** { *; }
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**

# jump3r (MP3 encoder): its LameEncoder wrapper uses javax.sound, which Android lacks; we use the mp3 package directly.
-dontwarn javax.sound.**
