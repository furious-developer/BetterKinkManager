# SQLCipher native & JNI bindings
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**

# Room entities, DAOs, and generated database classes
-keep class com.privatno.trezor.data.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# Media3 ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# CameraX
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# Biometric
-keep class androidx.biometric.** { *; }

# Coil GIF / ImageDecoder
-keep class coil.** { *; }
-dontwarn coil.**

# Coroutines
-dontwarn kotlinx.coroutines.**
