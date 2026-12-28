// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.update.DownloadRequest
import com.teleflip.app.update.UpdateDownloadProgress
import com.teleflip.app.update.UpdateDownloadResult
import com.teleflip.app.update.UpdateDownloader
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lifecycle-aware controller for in-app browser file downloads.
 *
 * Replaces the raw anonymous `Thread` in [BrowserActivity] so:
 * - Cancelling sets the cancellation flag AND interrupts the worker thread.
 * - [detachAndCancel] drops all UI callbacks immediately in `onDestroy`,
 *   ensuring the worker thread never retains a destroyed `BrowserActivity`
 *   or its views while winding down and preserving the partial file for
 *   Range resume.
 * - Directory resolution, SD fallback, and target sidecar lookup run on
 *   the worker thread instead of blocking the main thread.
 */
class BrowserDownloadController(
    private val downloadRunner: (DownloadRequest) -> UpdateDownloadResult = UpdateDownloader::download,
    private val uiDispatcher: (() -> Unit) -> Unit = { task ->
        Handler(Looper.getMainLooper()).post(task)
    },
    private val downloadDirectoryProvider: (Context, StorageLocationType) -> File = StorageManager::getDownloadDirectoryForType,
    private val targetResolver: (File, String, String, Long) -> File = BrowserDownload::resolveTarget,
    private val sdStagingRunner: (
        Context,
        String,
        Long,
        () -> Boolean,
        (File, Long) -> UpdateDownloadResult,
    ) -> Pair<String, UpdateDownloadResult> = SdBrowserStaging::download,
) {
    interface Callbacks {
        fun onProgress(
            fileName: String,
            progress: UpdateDownloadProgress,
        )

        fun onComplete(
            fileName: String,
            result: UpdateDownloadResult,
            stagedOnSd: Boolean = false,
        )
    }

    private data class DownloadOutcome(
        val fileName: String,
        val result: UpdateDownloadResult,
        val stagedOnSd: Boolean,
    )

    private val lock = Any()
    private val cancelled = AtomicBoolean(false)

    @Volatile
    private var callbacks: Callbacks? = null

    @Volatile
    private var activeFileName: String? = null

    @Volatile
    private var workerThread: Thread? = null

    @Volatile
    private var onIdleAfterFinish: (() -> Unit)? = null

    val isDownloading: Boolean
        get() = activeFileName != null

    val isCancelled: Boolean
        get() = cancelled.get()

    fun attach(callbacks: Callbacks) {
        this.callbacks = callbacks
    }

    fun start(
        url: String,
        userAgent: String,
        targetFile: File,
    ): Boolean =
        startWork(targetFile.name) {
            DownloadOutcome(
                fileName = targetFile.name,
                result = downloadRunner(request(url, userAgent, targetFile, targetFile.name)),
                stagedOnSd = false,
            )
        }

    fun start(
        context: Context,
        url: String,
        userAgent: String,
        fileName: String,
        contentLength: Long,
        selectedSd: Boolean,
    ): Boolean {
        val appContext = context.applicationContext ?: context
        val storageType = if (selectedSd) StorageLocationType.SD_CARD else StorageLocationType.INTERNAL
        return startWork(fileName) {
            runResolvedDownload(appContext, url, userAgent, fileName, contentLength, storageType, selectedSd)
        }
    }

    fun startSd(
        context: Context,
        url: String,
        userAgent: String,
        fileName: String,
        contentLength: Long,
    ): Boolean {
        val appContext = context.applicationContext ?: context
        return startWork(fileName) {
            val (savedName, result) =
                sdStagingRunner(appContext, fileName, contentLength, ::isWorkerCancelled) { target, budget ->
                    downloadRunner(request(url, userAgent, target, fileName, budget))
                }
            DownloadOutcome(savedName, result, stagedOnSd = true)
        }
    }

    private fun runResolvedDownload(
        appContext: Context,
        url: String,
        userAgent: String,
        fileName: String,
        contentLength: Long,
        storageType: StorageLocationType,
        selectedSd: Boolean,
    ): DownloadOutcome {
        var directoryError: IOException? = null
        val directory =
            try {
                downloadDirectoryProvider(appContext, storageType)
            } catch (error: IOException) {
                directoryError = error
                null
            }
        if (isWorkerCancelled()) {
            return DownloadOutcome(
                fileName = fileName,
                result = UpdateDownloadResult.Cancelled,
                stagedOnSd = selectedSd && directory == null,
            )
        }
        if (directory == null) {
            if (!selectedSd) {
                return DownloadOutcome(
                    fileName = fileName,
                    result = UpdateDownloadResult.Failed(directoryError?.message ?: "Downloads unavailable"),
                    stagedOnSd = false,
                )
            }
            val (savedName, result) =
                sdStagingRunner(appContext, fileName, contentLength, ::isWorkerCancelled) { target, budget ->
                    downloadRunner(request(url, userAgent, target, fileName, budget))
                }
            return DownloadOutcome(savedName, result, stagedOnSd = true)
        }
        val target = targetResolver(directory, fileName, url, contentLength)
        if (isWorkerCancelled()) {
            return DownloadOutcome(target.name, UpdateDownloadResult.Cancelled, stagedOnSd = false)
        }
        val result = downloadRunner(request(url, userAgent, target, target.name))
        return DownloadOutcome(target.name, result, stagedOnSd = false)
    }

    private fun startWork(
        fileName: String,
        work: () -> DownloadOutcome,
    ): Boolean {
        synchronized(lock) {
            if (activeFileName != null) return false
            activeFileName = fileName
            cancelled.set(false)
            onIdleAfterFinish = null
            val thread =
                Thread(
                    { runDownload(work) },
                    "TeleFlip-BrowserDownload",
                )
            workerThread = thread
            thread.start()
            return true
        }
    }

    /**
     * Requests cancellation of an active download and interrupts the worker
     * thread. Returns true if an uncancelled download was actively running.
     */
    fun cancel(): Boolean {
        synchronized(lock) {
            if (activeFileName == null || !cancelled.compareAndSet(false, true)) {
                return false
            }
            workerThread?.interrupt()
            return true
        }
    }

    /**
     * Detaches UI callbacks immediately and cancels any running download.
     * Returns true if a worker thread is still active and winding down.
     */
    fun detachAndCancel(onIdle: (() -> Unit)? = null): Boolean {
        callbacks = null
        synchronized(lock) {
            val active = activeFileName != null
            if (active) {
                cancelled.set(true)
                workerThread?.interrupt()
                onIdleAfterFinish = onIdle
            }
            return active
        }
    }

    private fun isWorkerCancelled(): Boolean = cancelled.get() || Thread.currentThread().isInterrupted

    private fun request(
        url: String,
        userAgent: String,
        targetFile: File,
        fileName: String,
        maxBytes: Long = Long.MAX_VALUE,
    ): DownloadRequest =
        DownloadRequest(
            url = url,
            targetFile = targetFile,
            onProgress = { progress ->
                val currentCallbacks = callbacks ?: return@DownloadRequest
                uiDispatcher {
                    if (callbacks === currentCallbacks) {
                        currentCallbacks.onProgress(fileName, progress)
                    }
                }
            },
            isCancelled = ::isWorkerCancelled,
            urlValidator = { BrowserDownload.isDownloadable(it) },
            userAgent = userAgent.ifBlank { "TeleFlip" },
            label = "Download",
            maxBytes = maxBytes,
        )

    private fun runDownload(work: () -> DownloadOutcome) {
        val outcome =
            try {
                work()
            } finally {
                val idleCallback =
                    synchronized(lock) {
                        activeFileName = null
                        workerThread = null
                        onIdleAfterFinish.also { onIdleAfterFinish = null }
                    }
                idleCallback?.let { callback -> uiDispatcher { callback() } }
            }
        val currentCallbacks = callbacks ?: return
        uiDispatcher {
            if (callbacks === currentCallbacks) {
                currentCallbacks.onComplete(outcome.fileName, outcome.result, outcome.stagedOnSd)
            }
        }
    }
}
