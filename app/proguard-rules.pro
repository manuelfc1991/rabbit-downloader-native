# Jetpack Compose
-keep class androidx.compose.** { *; }

# Retrofit
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.rabbit.downloader.data.** { *; }
-keep class com.rabbit.downloader.network.model.** { *; }

# Room
-keep class androidx.room.RoomDatabase
-keep class * extends androidx.room.RoomDatabase { *; }

# JNI / Native
-keepclasseswithmembernames class * {
    native <methods>;
}

# Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepnames class kotlinx.coroutines.android.AndroidExceptionPreHandler {}
-keepnames class kotlinx.coroutines.android.AndroidDispatcherFactory {}

# Enum values (often accessed by reflection)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
