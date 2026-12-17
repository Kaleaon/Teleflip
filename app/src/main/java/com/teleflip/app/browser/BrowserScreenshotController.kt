package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.ui.MenuOption
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Page screenshot (Via-browser parity), owned outside
 * [BrowserActivity] behind [BrowserModeControllers] like
 * the other mode entries.
 *
 * One LSK menu entry: Screenshot writes a PNG of the page
 * currently showing into the same downloads folder browser
 * downloads use — the phone's public Downloads, or the SD
 * card's per the storage switch — so the picture survives
 * the app being erased and can be shared from the gallery
 * or a file manager. The storage grant is asked for first
 * on Android 8.1 Go, exactly as for a download; without it
 * nothing is written to the wrong folder. Capturing the
 * same page twice keeps both pictures ([BrowserScreenshot]).
 *
 * The viewport is drawn into an opaque `RGB_565` bitmap on
 * the main thread, while Downloads directory resolution,
 * collision scanning, and lossless PNG compression run on
 * [backgroundExecutor] so UI input never stalls on slow
 * storage.
 *
 * Mini-app sessions never get the entry: a mini app's pages
 * are not Joe's to capture ([allowScreenshot] false).
 */
class BrowserScreenshotController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowScreenshot: Boolean = true,
    private val backgroundExecutor: Executor = DEFAULT_EXECUTOR,
    private val uiDispatcher: (() -> Unit) -> Unit = { task ->
        Handler(Looper.getMainLooper()).post(task)
    },
    private val downloadDirectoryProvider: (Context) -> File = StorageManager::getDownloadDirectory,
    private val bitmapFactory: (Int, Int, Bitmap.Config) -> Bitmap = Bitmap::createBitmap,
) {
    private val captureInFlight = AtomicBoolean(false)

    fun captureCurrentPage() {
        if (!allowScreenshot) return
        val fileName = BrowserScreenshot.fileName(webView.title, webView.url)
        if (fileName == null || webView.width <= 0 || webView.height <= 0) {
            announceSafe("This page cannot be captured")
            return
        }
        val activity = context as? AppCompatActivity
        if (activity != null && !BrowserDownloadPermission.ensure(activity)) return
        if (!captureInFlight.compareAndSet(false, true)) return

        val bitmap = captureViewportBitmap()
        if (bitmap == null) {
            captureInFlight.set(false)
            announceSafe("Screenshot could not be saved")
            return
        }

        try {
            backgroundExecutor.execute {
                val savedName =
                    try {
                        saveBitmapAsPng(bitmap, fileName)
                    } finally {
                        bitmap.recycle()
                        captureInFlight.set(false)
                    }
                val message =
                    if (savedName != null) {
                        "Screenshot saved as $savedName"
                    } else {
                        "Screenshot could not be saved"
                    }
                postAnnouncement(message)
            }
        } catch (_: Exception) {
            bitmap.recycle()
            captureInFlight.set(false)
            announceSafe("Screenshot could not be saved")
        }
    }

    /** The screenshot entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowScreenshot) return
        options.add(MenuOption(options.size + 1, "📸 Screenshot") { captureCurrentPage() })
    }

    private fun captureViewportBitmap(): Bitmap? {
        var bitmap: Bitmap? = null
        return try {
            val allocated = bitmapFactory(webView.width, webView.height, Bitmap.Config.RGB_565)
            bitmap = allocated
            webView.draw(Canvas(allocated))
            allocated
        } catch (_: OutOfMemoryError) {
            bitmap?.recycle()
            null
        } catch (_: Exception) {
            bitmap?.recycle()
            null
        }
    }

    private fun saveBitmapAsPng(
        bitmap: Bitmap,
        fileName: String,
    ): String? {
        var target: File? = null
        return try {
            val directory = downloadDirectoryProvider(context)
            if (!directory.exists() && !directory.mkdirs()) {
                return null
            }
            val uniqueName =
                BrowserScreenshot.uniqueFileName(fileName, directory.list()?.toSet().orEmpty())
            val file = File(directory, uniqueName)
            target = file
            val written =
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
                }
            if (written) {
                uniqueName
            } else {
                file.delete()
                null
            }
        } catch (_: OutOfMemoryError) {
            target?.delete()
            null
        } catch (_: Exception) {
            target?.delete()
            null
        }
    }

    private fun postAnnouncement(message: String) {
        uiDispatcher {
            announceSafe(message)
        }
    }

    private fun announceSafe(message: String) {
        val activity = context as? Activity
        if (activity != null && (activity.isFinishing || activity.isDestroyed)) return
        announce(message)
    }

    private companion object {
        /** PNG is lossless; the quality value is ignored. */
        const val PNG_QUALITY = 100

        val DEFAULT_EXECUTOR: Executor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "TeleFlip-BrowserScreenshot").apply { isDaemon = true }
            }
    }
}
