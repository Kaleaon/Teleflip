// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.teleflip.app.update.DownloadRequest
import com.teleflip.app.update.UpdateDownloadProgress
import com.teleflip.app.update.UpdateDownloadResult
import com.teleflip.app.update.UpdateDownloader
import java.io.File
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
 */
class BrowserDownloadController(
    private val downloadRunner: (DownloadRequest) -> UpdateDownloadResult = UpdateDownloader::download,
    private val uiDispatcher: (() -> Unit) -> Unit = { task ->
        Handler(Looper.getMainLooper()).post(task)
    },
) {
    interface Callbacks {
        fun onProgress(
            fileName: String,
            progress: UpdateDownloadProgress,
        )

        fun onComplete(
            fileName: String,
            result: UpdateDownloadResult,
        )
    }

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
            targetFile.name to downloadRunner(request(url, userAgent, targetFile, targetFile.name))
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
            SdBrowserStaging.download(appContext, fileName, contentLength, ::isWorkerCancelled) { target, budget ->
                downloadRunner(request(url, userAgent, target, fileName, budget))
            }
        }
    }

    private fun startWork(
        fileName: String,
        work: () -> Pair<String, UpdateDownloadResult>,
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

    private fun runDownload(work: () -> Pair<String, UpdateDownloadResult>) {
        val (fileName, result) =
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
                currentCallbacks.onComplete(fileName, result)
            }
        }
    }
}
