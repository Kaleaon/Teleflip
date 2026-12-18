// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import com.teleflip.app.AppProcess
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.storage.BrowserStorage
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * WebView lifecycle, memory-trim, and full teardown helper for [BrowserActivity].
 *
 * Kept outside [BrowserActivity] so the Activity stays under Detekt's
 * `LargeClass` threshold and lifecycle behavior is directly unit-testable.
 */
object BrowserWebViewLifecycle {
    /** Matches [MemoryTrimPolicy.TRIM_HEAVY_CACHE_LEVEL]. */
    const val TRIM_CLEAR_LEVEL: Int = MemoryTrimPolicy.TRIM_HEAVY_CACHE_LEVEL

    fun onPause(webView: WebView?) {
        webView?.onPause()
        webView?.pauseTimers()
    }

    fun onResume(webView: WebView?) {
        webView?.resumeTimers()
        webView?.onResume()
    }

    fun shouldClearCacheOnTrim(level: Int): Boolean = MemoryTrimPolicy.shouldClearHeavyCaches(level)

    fun onTrimMemory(
        webView: WebView?,
        level: Int,
    ) {
        if (webView != null && MemoryTrimPolicy.shouldClearHeavyCaches(level)) {
            webView.clearCache(false)
            webView.clearFormData()
        }
    }

    /**
     * Full WebView teardown: stops loading, detaches all Activity-capturing
     * callbacks, loads `about:blank`, clears history, RAM cache, and form
     * data, resets any software layer, removes from its container, removes
     * child views, and destroys the WebView.
     */
    fun destroy(
        container: ViewGroup,
        webView: WebView,
    ) {
        webView.stopLoading()
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = null
        webView.setDownloadListener(null)
        webView.loadUrl("about:blank")
        webView.clearHistory()
        webView.clearCache(false)
        webView.clearFormData()
        webView.setLayerType(View.LAYER_TYPE_NONE, null)
        container.removeView(webView)
        webView.removeAllViews()
        webView.destroy()
    }

    /**
     * Teardown after the renderer process died. The instance is
     * never usable again and most of [destroy]'s sequence (stopping
     * loads, loading `about:blank`, clearing history and cache) is
     * meaningless or unsafe on it, so this detaches Activity-capturing
     * clients, resets any software layer, removes it from its container,
     * drops its child views, and destroys it. The caller builds a fresh
     * WebView in its place.
     */
    fun destroyAfterRenderProcessGone(
        container: ViewGroup,
        webView: WebView,
    ) {
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = null
        webView.setDownloadListener(null)
        webView.setLayerType(View.LAYER_TYPE_NONE, null)
        container.removeView(webView)
        webView.removeAllViews()
        webView.destroy()
    }
}

/**
 * Coordinates clean `:browser` process shutdown once all [BrowserActivity]
 * instances are destroyed and no download is active.
 *
 * When [BrowserStorage] has pending writes, dispatches the flush to a
 * single-thread background I/O executor and schedules process termination
 * on the main looper only after the flush finishes. Clean sessions skip
 * disk I/O completely. Never terminates outside the `:browser` process.
 */
object BrowserProcessTerminator {
    private val activeActivities = AtomicInteger(0)

    private val defaultFlushExecutor: Executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "browser-storage-flush").apply { isDaemon = true }
        }

    internal var isBrowserProcessProvider: () -> Boolean = { AppProcess.isBrowserProcess() }
    internal var hasPendingWrites: () -> Boolean = { BrowserStorage.hasPendingWrites() }
    internal var flushStorage: (Context) -> Unit = { context -> BrowserStorage.flush(context) }
    internal var flushExecutor: Executor = defaultFlushExecutor
    internal var scheduleOnMain: (() -> Unit) -> Unit = { task ->
        Handler(Looper.getMainLooper()).post(task)
    }
    internal var terminateProcess: () -> Unit = { Process.killProcess(Process.myPid()) }

    fun onActivityCreated() {
        activeActivities.incrementAndGet()
    }

    fun onActivityDestroyed(
        context: Context,
        hasActiveDownload: Boolean,
    ) {
        val remaining = activeActivities.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) {
            activeActivities.set(0)
            if (!hasActiveDownload) {
                flushAndTerminateIfIdle(context.applicationContext)
            }
        }
    }

    fun onDownloadIdleAfterDestroy(context: Context) {
        if (activeActivities.get() == 0) {
            flushAndTerminateIfIdle(context.applicationContext)
        }
    }

    private fun flushAndTerminateIfIdle(appContext: Context) {
        if (!hasPendingWrites()) {
            scheduleTerminationIfIdle()
            return
        }
        flushExecutor.execute {
            try {
                flushStorage(appContext)
            } finally {
                scheduleTerminationIfIdle()
            }
        }
    }

    private fun scheduleTerminationIfIdle() {
        if (!isBrowserProcessProvider()) return
        scheduleOnMain {
            if (activeActivities.get() == 0 && isBrowserProcessProvider()) {
                terminateProcess()
            }
        }
    }

    internal fun resetForTest() {
        activeActivities.set(0)
        isBrowserProcessProvider = { AppProcess.isBrowserProcess() }
        hasPendingWrites = { BrowserStorage.hasPendingWrites() }
        flushStorage = { context -> BrowserStorage.flush(context) }
        flushExecutor = defaultFlushExecutor
        scheduleOnMain = { task -> Handler(Looper.getMainLooper()).post(task) }
        terminateProcess = { Process.killProcess(Process.myPid()) }
    }
}
