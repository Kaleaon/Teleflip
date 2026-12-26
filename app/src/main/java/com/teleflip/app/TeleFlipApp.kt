package com.teleflip.app

import android.app.Application
import android.os.Build
import android.webkit.WebView
import coil.Coil
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.airbnb.lottie.LottieCompositionFactory
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.media.addTeleFlipMediaResolver
import com.teleflip.app.model.ImageCachePolicy
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.TeleFlipNotificationService
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.security.CredentialStore
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.storage.MediaCachePruneWorker
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.update.UpdateCheckWorker
import org.telegram.messenger.ApplicationLoader

class TeleFlipApp : Application() {
    @Volatile
    private var browserProcess: Boolean = false

    override fun onCreate() {
        super.onCreate()
        browserProcess = AppProcess.isBrowserProcess()
        if (browserProcess) {
            configureBrowserProcessWebView()
            BrowserStorage.warmCacheAsync(this)
            return
        }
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
        StorageManager.warmCacheAsync(this)
        CredentialStore.warmPasscodeHashAsync(this)
        NotificationHelper.ensureChannels(this)

        // Daily self-update check (1.0.7): KEEP means one schedule only.
        UpdateCheckWorker.enqueueDaily(this)
        // Daily media cache pruning: KEEP means one schedule only.
        MediaCachePruneWorker.enqueueDaily(this)

        val telegramManager = TelegramManager.getInstance(this)
        if (telegramManager.backgroundPushEnabled) {
            TeleFlipNotificationService.startOrStop(this, true)
        }

        val imageLoader =
            ImageLoader
                .Builder(this)
                // Decode opaque images as RGB_565 (2 bytes/px) to halve
                // bitmap heap pressure; Coil keeps ARGB_8888 when alpha is present.
                .allowRgb565(true)
                // Heap family #145/#146 (Dec 12 2026): Coil's defaults
                // retain 25% of the heap (~12 MiB of the SC3218's
                // 48 MiB) and 2% of the volume on disk. Cap both —
                // see ImageCachePolicy.
                .memoryCache {
                    MemoryCache
                        .Builder(this)
                        .maxSizeBytes(ImageCachePolicy.memoryCacheBytes(Runtime.getRuntime().maxMemory()).toInt())
                        .build()
                }.diskCache {
                    DiskCache
                        .Builder()
                        .directory(StorageManager.getCacheDirectory(this).resolve("image_cache"))
                        .maxSizeBytes(ImageCachePolicy.DISK_CACHE_BYTES)
                        .build()
                }.components {
                    addTeleFlipMediaResolver()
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

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (browserProcess) return
        // Heap family #145/#146: under memory pressure clear heavy
        // re-fetchable caches (Coil bitmaps, Lottie compositions, and
        // resolved media paths) — all re-decode or re-resolve on demand;
        // a dead process does not come back.
        if (MemoryTrimPolicy.shouldClearHeavyCaches(level)) {
            Coil.imageLoader(this).memoryCache?.clear()
            LottieCompositionFactory.clearCache(this)
            FallbackMediaResolver.clearResolvedPathCache()
        }
        TelegramManager.getInstanceOrNull()?.onTrimMemory(level)
    }

    companion object {
        internal fun configureBrowserProcessWebView(
            sdkInt: Int = Build.VERSION.SDK_INT,
            setSuffix: (String) -> Unit = { suffix ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    WebView.setDataDirectorySuffix(suffix)
                }
            },
        ) {
            if (sdkInt < Build.VERSION_CODES.P) return
            try {
                setSuffix(AppProcess.BROWSER_WEBVIEW_DATA_SUFFIX)
            } catch (t: Throwable) {
                android.util.Log.w("TeleFlipApp", "Failed to set WebView data directory suffix", t)
            }
        }
    }
}
