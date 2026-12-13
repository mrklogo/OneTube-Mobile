# OneTube production R8 / ProGuard keep rules
# Preserves bundled SQLite, Room, Kotlinx Serialization, Moshi, Media3/ExoPlayer + GPU Effects,
# OkHttp, Coil, and OneTube data/network models for release shrinking.

# Preserve line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Moshi & Reflective/KSP JSON adapters
-keep class com.squareup.moshi.** { *; }
-keep class com.example.**JsonAdapter { *; }
-keepclasseswithmembers class * {
    @com.squareup.moshi.* <methods>;
}
-dontwarn com.squareup.moshi.**

# Bundled AndroidX SQLite (including JNI native bindings) & Room
-keep class androidx.sqlite.** { *; }
-keep class androidx.sqlite.driver.bundled.** { *; }
-keepclasseswithmembernames class androidx.sqlite.driver.bundled.** {
    native <methods>;
}
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**

# AndroidX Media3 (ExoPlayer, Session, Effect / GL GPU Upscaler)
-keep class androidx.media3.** { *; }
-keepclassmembers class androidx.media3.effect.** { *; }
-keepclassmembers class com.example.player.CasUpscalerEffect { *; }
-keepclassmembers class com.example.player.CasShaderProgram { *; }
-dontwarn androidx.media3.**

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# Coil image loading
-keep class coil.** { *; }
-dontwarn coil.**

# OneTube data models & network DTOs
-keep class com.example.data.model.** { *; }
-keep class com.example.network.** { *; }
-keep class com.example.sync.** { *; }
