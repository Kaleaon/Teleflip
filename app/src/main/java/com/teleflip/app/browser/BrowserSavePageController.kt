package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.ui.MenuOption
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
 * Downloads directory resolution, directory creation, and collision
 * scanning run on [backgroundExecutor] so UI input never stalls on
 * slow storage, then `WebView.saveWebArchive` and announcements
 * dispatch back through [uiDispatcher].
 *
 * Mini-app sessions never get the entry: a mini app's pages are
 * not Joe's to archive ([allowSavePage] false).
 */
class BrowserSavePageController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowSavePage: Boolean = true,
    private val backgroundExecutor: Executor = DEFAULT_EXECUTOR,
    private val uiDispatcher: (() -> Unit) -> Unit = { task ->
        Handler(Looper.getMainLooper()).post(task)
    },
    private val downloadDirectoryProvider: (Context) -> File = StorageManager::getDownloadDirectory,
) {
    private val saveInFlight = AtomicBoolean(false)

    fun saveCurrentPage() {
        if (!allowSavePage) return
        val fileName = BrowserSavePage.fileName(webView.title, webView.url)
        if (fileName == null) {
            announceSafe("This page cannot be saved")
            return
        }
        val activity = context as? AppCompatActivity
        val useSd = StorageManager.getRequestedStorageType(context) == StorageLocationType.SD_CARD
        if (!useSd && activity != null && !BrowserDownloadPermission.ensure(activity)) return
        if (!saveInFlight.compareAndSet(false, true)) return

        try {
            backgroundExecutor.execute {
                val (target, errorMessage) = resolveArchiveTarget(fileName, useSd)
                if (target == null) {
                    saveInFlight.set(false)
                    postAnnouncement(errorMessage ?: "Page could not be saved")
                    return@execute
                }
                postArchiveSave(target)
            }
        } catch (_: Exception) {
            saveInFlight.set(false)
            announceSafe("Page could not be saved")
        }
    }

    /** The save-page entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowSavePage) return
        options.add(MenuOption(options.size + 1, "💾 Save page") { saveCurrentPage() })
    }

    private fun resolveArchiveTarget(
        fileName: String,
        useSd: Boolean,
    ): Pair<File?, String?> =
        try {
            val directory = downloadDirectoryProvider(context)
            if (!directory.exists() && !directory.mkdirs()) {
                null to "Page could not be saved"
            } else {
                val uniqueName =
                    BrowserSavePage.uniqueFileName(fileName, directory.list()?.toSet().orEmpty())
                File(directory, uniqueName) to null
            }
        } catch (e: IOException) {
            val message =
                if (useSd) {
                    "SD page archives need direct Downloads access. File downloads support the granted SD folder."
                } else {
                    e.message ?: "Downloads unavailable"
                }
            null to message
        } catch (_: Exception) {
            null to "Page could not be saved"
        }

    private fun postArchiveSave(target: File) {
        val dispatched =
            try {
                uiDispatcher {
                    if (isActivityFinishingOrDestroyed()) {
                        saveInFlight.set(false)
                        return@uiDispatcher
                    }
                    try {
                        webView.saveWebArchive(target.absolutePath, false) { savedPath ->
                            saveInFlight.set(false)
                            if (savedPath != null) {
                                announceSafe("Page saved as ${target.name}")
                            } else {
                                announceSafe("Page could not be saved")
                            }
                        }
                    } catch (_: Exception) {
                        saveInFlight.set(false)
                        announceSafe("Page could not be saved")
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        if (!dispatched) {
            saveInFlight.set(false)
        }
    }

    private fun postAnnouncement(message: String) {
        try {
            uiDispatcher {
                announceSafe(message)
            }
        } catch (_: Exception) {
            // Best-effort UI notification; ignore if dispatcher rejects after teardown.
        }
    }

    private fun announceSafe(message: String) {
        if (isActivityFinishingOrDestroyed()) return
        announce(message)
    }

    private fun isActivityFinishingOrDestroyed(): Boolean {
        val activity = context as? Activity
        return activity != null && (activity.isFinishing || activity.isDestroyed)
    }

    private companion object {
        val DEFAULT_EXECUTOR: Executor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "TeleFlip-BrowserSavePage").apply { isDaemon = true }
            }
    }
}
