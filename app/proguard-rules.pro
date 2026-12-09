# Keep entry points, background service, and JNI/reflection-sensitive media decoders
-keep class com.example.service.ServerService { *; }
-keep class com.example.MainActivity { *; }

# Preserve Media3 FFmpeg JNI bridge and decoder native callbacks in minified release builds
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keepclassmembers class androidx.media3.decoder.** {
    native <methods>;
    <init>(...);
}

# Preserve stack traces for crash diagnostics while keeping R8 minification active
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
