# ProGuard rules for OneDownloader
-keep class kotlinx.serialization.** { *; }
-keep class net.savefrom.helper.** { *; }
-keep class com.onedownloader.app.** { *; }
-keepnames class * implements kotlinx.serialization.KSerializer

# OkHttp
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-dontwarn okhttp3.**

# Coil
-keep class coil3.** { *; }

# Coroutines
-keep class kotlinx.coroutines.** { *; }

# DataStore
-keep class androidx.datastore.** { *; }

# WorkManager
-keep class androidx.work.** { *; }