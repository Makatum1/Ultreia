# Ultreia R8 / ProGuard Rules

# Preservar información de firmas genéricas y anotaciones (necesario para Gson, Room y Compose)
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# Modelos de datos, copias de seguridad, IA y geocodificación (serialización Gson)
-keep class com.example.data.model.** { *; }
-keep class com.example.data.backup.** { *; }
-keep class com.example.data.ai.** { *; }
-keep class com.example.data.geo.** { *; }
-keep class com.example.ui.settings.LanguageMode { *; }

# Room Database
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# MapLibre SDK & WebView JavascriptInterface
-keep class org.maplibre.** { *; }
-dontwarn org.maplibre.**
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Google Play Services Auth & Drive
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**
-dontwarn com.google.api.**
-dontwarn com.google.common.**

# OkHttp / Okio / Coroutines
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
