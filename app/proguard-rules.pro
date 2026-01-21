# Jetpack Compose
-keep class androidx.compose.** { *; }

# Retrofit - CRITICAL: Preserve generic signatures for API interfaces
-keepattributes Signature, Exceptions, *Annotation*, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Keep our API service interfaces and models with full generic type info
-keep interface com.rabbit.downloader.network.** { *; }
-keep class com.rabbit.downloader.network.model.** { *; }
-keep class com.rabbit.downloader.data.** { *; }

# Retrofit core
-keep class retrofit2.** { *; }
-keep class okhttp3.** { *; }
-keep class com.google.gson.** { *; }
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# Room
-keep class androidx.room.RoomDatabase
-keep class * extends androidx.room.RoomDatabase { *; }

# JNI / Native
-keepclasseswithmembernames class * {
    native <methods>;
}

# --- TOTAL ENGINE PROTECTION ---
-keep class com.yausername.** { *; }
-keep interface com.yausername.** { *; }
-keep enum com.yausername.** { *; }
-dontwarn com.yausername.**

# --- APACHE COMMONS (Used for unzipping the engine) ---
-keep class org.apache.commons.compress.** { *; }
-dontwarn org.apache.commons.compress.**

# Prevent obfuscation of our own app during engine initialization
-keep class com.rabbit.downloader.** { *; }

# Coroutines
-keepnames class kotlinx.coroutines.** { *; }

# Enum values
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
