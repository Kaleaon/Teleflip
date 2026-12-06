# BUILD-03 — R8 keep rules for TeleFlip. Single source of truth:
# Gradle release builds (AGP 8.6.0) and the manual pipeline
# (package.sh, R8 8.6.2-dev) both read this file.
# Landed by the 2026-12-06 08:30 hourly run (BUILD-03 step 1);
# spec: hidden_files/build-03-r8-minification-implementation-spec.md.

# TDLib — instantiated by class NAME via Class.forName in
# TelegramManager.kt (:1224, :1354-1372, :1383). Renaming or removing
# any TdApi class breaks replies, reactions, and generic function
# dispatch at runtime. Keep the whole tree (TDLib's documented rule).
-keep class org.drinkless.tdlib.** { *; }
# JNI boundary (System.loadLibrary("tdjni"), TelegramManager.kt:840).
-keepclasseswithmembernames class * { native <methods>; }

# Android baseline (AGP supplies these on the Gradle path via
# proguard-android-optimize.txt; the manual path has no defaults,
# so they live here).
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# Manifest components (explicit — the manual path has no manifest
# keep generation). Covers TeleFlipApp, MainActivity, BrowserActivity,
# CallAudioService, TeleFlipNotificationService, BootReceiver,
# AdbReportReceiver.
-keep class com.teleflip.app.TeleFlipApp { *; }
-keep class com.teleflip.app.MainActivity { *; }
-keep class com.teleflip.app.browser.BrowserActivity { *; }
-keep class com.teleflip.app.calls.CallAudioService { *; }
-keep class com.teleflip.app.notifications.TeleFlipNotificationService { *; }
-keep class com.teleflip.app.notifications.BootReceiver { *; }
-keep class com.teleflip.app.report.AdbReportReceiver { *; }

# WorkManager workers — instantiated by class name.
-keep class com.teleflip.app.storage.MediaMigrationWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.teleflip.app.update.UpdateCheckWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# org.webrtc.LoggingJni is native-side JNI glue: referenced by
# org.webrtc.Logging (ntgcalls' webrtc.jar) but present in no input
# jar. d8 ships the same absence silently; R8 must not fail for it.
-dontwarn org.webrtc.LoggingJni
