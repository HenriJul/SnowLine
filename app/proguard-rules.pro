# Snowline ProGuard / R8 optimization rules

# Keep MapLibre JNI & reflection classes
-keep class org.maplibre.android.** { *; }
-dontwarn org.maplibre.android.**
-keep class org.maplibre.geojson.** { *; }
-dontwarn org.maplibre.geojson.**

# Keep Google Play Services Location classes
-keep class com.google.android.gms.location.** { *; }
-dontwarn com.google.android.gms.**

# Keep AndroidX Altitude Converter protobuf internals
-keep class androidx.core.location.altitude.** { *; }
-dontwarn androidx.core.location.altitude.**

# Strip verbose debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
