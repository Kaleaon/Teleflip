package com.teleflip.app

import android.app.Application
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.TeleFlipNotificationService
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.update.UpdateCheckWorker
import org.telegram.messenger.ApplicationLoader

class TeleFlipApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Crash-report port (P-01): the uncaught handler installs
        // FIRST — before TelegramManager starts and before the
        // notification service starts — so a crash anywhere after
        // this point lands a CRASH report in the on-device queue.
        // MainActivity calls init again; that call is a no-op for
        // the handler (AdbReporter.installUncaughtHandler).
        //
        // 1.1.4: the whole reporter startup sits behind a Throwable
        // guard of its own. 1.1.3 crashed at startup on an API 27
        // phone with every JVM test green; whatever the reporter
        // path hits on a given device — an Exception or a linkage
        // Error — it must never take app start down with it. The
        // reporter is a witness, never a cause.
        try {
            AdbReporter.init(this)
            // Crash-report port (P-04, spec §5.3): the app lifecycle
            // opens and closes the breadcrumb trail — a crash report
            // then shows the run started here.
            AdbReporter.recordBreadcrumb("lifecycle", "app start")
            // Crash-report port (P-02/P-06, spec §5.4): the previous
            // run's exit is inspected before TelegramManager starts —
            // a native crash, ANR, or low-memory kill (API 30+) or an
            // unclean end on older APIs (the clean-shutdown marker)
            // files a CRASH report in the on-device queue.
            AdbReporter.inspectPreviousRun(this)
        } catch (t: Throwable) {
            android.util.Log.e("TeleFlipApp", "Crash reporter startup failed; continuing without it", t)
        }
        ApplicationLoader.applicationContext = this
        com.teleflip.app.storage.FallbackMediaResolver.applicationContext = this
        NotificationHelper.ensureChannels(this)

        // Daily self-update check (1.0.7): KEEP means one schedule only.
        UpdateCheckWorker.enqueueDaily(this)

        val telegramManager = TelegramManager.getInstance(this)
        if (telegramManager.backgroundPushEnabled) {
            TeleFlipNotificationService.startOrStop(this, true)
        }

        val imageCacheDir = StorageManager.getCacheDirectory(this).resolve("image_cache")
        val imageLoader =
            ImageLoader
                .Builder(this)
                .diskCache {
                    DiskCache
                        .Builder()
                        .directory(imageCacheDir)
                        .build()
                }.components {
                    add(TgsDecoder.Factory())
                    add(VideoFrameDecoder.Factory())
                    if (Build.VERSION.SDK_INT >= 28) {
                        add(ImageDecoderDecoder.Factory())
                    } else {
                        add(GifDecoder.Factory())
                    }
                }.build()
        Coil.setImageLoader(imageLoader)
        // Crash-report port (P-04, spec §5.3): the trail's closing
        // line — the run reached a ready app.
        AdbReporter.recordBreadcrumb("lifecycle", "app ready")
    }
}
