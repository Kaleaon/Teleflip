package com.teleflip.app.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.ui.MenuOption
import java.io.File
import java.io.FileOutputStream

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
 * Mini-app sessions never get the entry: a mini app's pages
 * are not Joe's to capture ([allowScreenshot] false).
 */
class BrowserScreenshotController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowScreenshot: Boolean = true,
) {
    fun captureCurrentPage() {
        if (!allowScreenshot) return
        val fileName = BrowserScreenshot.fileName(webView.title, webView.url)
        if (fileName == null || webView.width <= 0 || webView.height <= 0) {
            announce("This page cannot be captured")
            return
        }
        val activity = context as? AppCompatActivity
        if (activity != null && !BrowserDownloadPermission.ensure(activity)) return
        val directory = StorageManager.getDownloadDirectory(context)
        if (!directory.exists() && !directory.mkdirs()) {
            announce("Screenshot could not be saved")
            return
        }
        val uniqueName =
            BrowserScreenshot.uniqueFileName(fileName, directory.list()?.toSet().orEmpty())
        val target = File(directory, uniqueName)
        if (writePng(target)) {
            announce("Screenshot saved as $uniqueName")
        } else {
            announce("Screenshot could not be saved")
        }
    }

    /** The screenshot entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowScreenshot) return
        options.add(MenuOption(options.size + 1, "📸 Screenshot") { captureCurrentPage() })
    }

    private fun writePng(target: File): Boolean {
        val bitmap =
            Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
        return try {
            webView.draw(Canvas(bitmap))
            FileOutputStream(target).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
            }
        } catch (_: Exception) {
            target.delete()
            false
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        /** PNG is lossless; the quality value is ignored. */
        const val PNG_QUALITY = 100
    }
}
