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
-keep,includedescriptorclasses class nl.onetube.**$$serializer { *; }
-keepclassmembers class nl.onetube.** {
    *** Companion;
}
-keepclasseswithmembers class nl.onetube.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Moshi & Reflective/KSP JSON adapters
-keep class com.squareup.moshi.** { *; }
-keep class nl.onetube.**JsonAdapter { *; }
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
-keepclassmembers class nl.onetube.player.CasUpscalerEffect { *; }
-keepclassmembers class nl.onetube.player.CasShaderProgram { *; }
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
-keep class nl.onetube.data.model.** { *; }
-keep class nl.onetube.network.** { *; }
-keep class nl.onetube.sync.** { *; }
