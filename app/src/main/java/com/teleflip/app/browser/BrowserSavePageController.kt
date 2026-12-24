package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.ui.MenuOption
import java.io.File

/**
 * Save page (Via-browser parity), owned outside [BrowserActivity]
 * behind [BrowserModeControllers] like the other mode entries.
 *
 * One LSK menu entry: Save page writes the page currently showing
 * as a web archive (`.mht`, readable offline with its images) into
 * the same downloads folder browser downloads use — the phone's
 * public Downloads, or the SD card's per the storage switch — so
 * the saved page survives the app being erased. The storage grant
 * is asked for first on Android 8.1 Go, exactly as for a download;
 * without it nothing is written to the wrong folder. Saving the
 * same page twice keeps both archives ([BrowserSavePage]).
 *
 * Mini-app sessions never get the entry: a mini app's pages are
 * not Joe's to archive ([allowSavePage] false).
 */
class BrowserSavePageController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowSavePage: Boolean = true,
) {
    fun saveCurrentPage() {
        if (!allowSavePage) return
        val fileName = BrowserSavePage.fileName(webView.title, webView.url)
        if (fileName == null) {
            announce("This page cannot be saved")
            return
        }
        val activity = context as? AppCompatActivity
        val useSd = StorageManager.getRequestedStorageType(context) == com.teleflip.app.storage.StorageLocationType.SD_CARD
        if (!useSd && activity != null && !BrowserDownloadPermission.ensure(activity)) return
        val directory =
            try {
                StorageManager.getDownloadDirectory(context)
            } catch (e: java.io.IOException) {
                val message =
                    if (useSd) {
                        "SD page archives need direct Downloads access. File downloads support the granted SD folder."
                    } else {
                        e.message ?: "Downloads unavailable"
                    }
                announce(message)
                return
            }
        if (!directory.exists() && !directory.mkdirs()) {
            announce("Page could not be saved")
            return
        }
        val uniqueName =
            BrowserSavePage.uniqueFileName(fileName, directory.list()?.toSet().orEmpty())
        val target = File(directory, uniqueName)
        webView.saveWebArchive(target.absolutePath, false) { savedPath ->
            if (savedPath != null) {
                announce("Page saved as $uniqueName")
            } else {
                announce("Page could not be saved")
            }
        }
    }

    /** The save-page entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowSavePage) return
        options.add(MenuOption(options.size + 1, "💾 Save page") { saveCurrentPage() })
    }
}
