# Taka Cam ProGuard / R8 Rules

# Keep CameraX & Camera2Interop providers and capture callback plumbing
-keep class androidx.camera.** { *; }
-keep interface androidx.camera.** { *; }
-dontwarn androidx.camera.**

# Keep Camera2 Interop and Android Camera2 classes
-keep class android.hardware.camera2.** { *; }

# Keep DataStore Preferences classes
-keep class androidx.datastore.** { *; }
-dontwarn androidx.datastore.**

# Keep Kotlin coroutines metadata & dispatchers
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Keep Compose runtime internals
-keep class androidx.compose.runtime.** { *; }

# Preserve line numbers for clean crash stack traces
-keepattributes SourceFile,LineNumberTable
