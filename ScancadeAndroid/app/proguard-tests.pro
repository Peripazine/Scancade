# Only with -PtestRelease: what the phone tests call must keep its name and stay in the app.
-keep class com.scancade.scanner.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.work.** { *; }
-keep class com.google.common.util.concurrent.** { *; }
-keep class androidx.tracing.** { *; }
-keep class androidx.concurrent.futures.** { *; }
-dontwarn **
