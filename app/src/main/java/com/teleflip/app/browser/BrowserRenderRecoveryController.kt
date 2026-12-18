// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.WebView
import android.webkit.WebViewClient
import com.teleflip.app.R
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * Renderer-death recovery, owned outside [BrowserActivity] like
 * the other browser controllers: slice 192 wired it into the
 * activity directly and pushed the class past its size and
 * function-count limits, so the wiring lives here and the
 * activity only delegates.
 *
 * The renderer process died — crashed, or killed by the system
 * to reclaim memory on this low-memory phone. Unhandled, the
 * platform crashes the whole app; handled, the dead WebView
 * (never usable again) is destroyed, a fresh one is built with
 * all its controllers, and [BrowserRenderProcessRecovery]
 * decides what it shows: the page reloaded once, the keypad
 * error page if the same page kills the renderer again before
 * finishing, or the start page when nothing is restorable.
 * The focus zone Joe was in is kept.
 *
 * The activity surface this needs is `internal`: the controller
 * is part of the browser package, not a general-purpose API.
 */
class BrowserRenderRecoveryController(
    private val activity: BrowserActivity,
) {
    /**
     * Last address whose renderer died, and how many times in a
     * row without a page finishing in between. Drives the
     * one-automatic-reload loop guard in
     * [BrowserRenderProcessRecovery]; a finished page clears both.
     */
    private var failureUrl: String? = null
    private var failureCount = 0

    /** A finished page clears the loop guard: the next death is a new incident. */
    fun onPageFinished() {
        failureUrl = null
        failureCount = 0
    }

    /**
     * Entry point for `WebViewClient.onRenderProcessGone`.
     * Always returns true — returning false crashes the whole
     * app — even when there is nothing to recover (the activity
     * is finishing, or the dead view is no longer the current
     * one).
     */
    fun onRenderProcessGone(
        deadView: WebView,
        didCrash: Boolean,
    ): Boolean {
        if (!activity.isFinishing && !activity.isDestroyed && deadView === activity.webView) {
            recover(deadView, didCrash)
        }
        return true
    }

    private fun recover(
        deadView: WebView,
        didCrash: Boolean,
    ) {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = deadView.url?.takeIf { it != BrowserActivity.TEST_PAGE_BASE_URL },
                errorUrl = activity.errorUrl,
                fallbackUrl = activity.intent?.getStringExtra(BrowserActivity.EXTRA_URL),
                lastFailedUrl = failureUrl,
                consecutiveFailures = failureCount,
            )
        failureUrl = decision.url
        failureCount = decision.failureCount
        // The address bar is bound before the first WebView is
        // built, so it is always initialized by the time a
        // renderer can die.
        val addressBarHadFocus = activity.addressBar.editText.hasFocus()
        // No link-collect invalidation here:
        // setupWebView() below starts a new
        // process-wide generation itself.
        activity.readerMode = false
        activity.controller.forceScrollMode()
        activity.tvProgress.text = ""
        activity.detachWebViewControllers(false)
        BrowserWebViewLifecycle.destroyAfterRenderProcessGone(activity.webViewContainer, deadView)
        activity.setupWebView()
        when (decision.action) {
            BrowserRenderProcessRecovery.Action.RELOAD -> {
                StatusMessageDispatcher.showStatus(
                    activity,
                    activity.getString(
                        if (didCrash) {
                            R.string.browser_render_gone_reloading
                        } else {
                            R.string.browser_render_gone_killed_reloading
                        },
                    ),
                )
                activity.loadPage(decision.url.orEmpty())
            }
            BrowserRenderProcessRecovery.Action.SHOW_ERROR ->
                showErrorPage(
                    decision.url.orEmpty(),
                    activity.getString(R.string.browser_render_gone_title),
                    activity.getString(R.string.browser_render_gone_detail),
                )
            BrowserRenderProcessRecovery.Action.START_PAGE -> {
                activity.errorUrl = null
                activity.loadTestPage()
            }
        }
        if (!addressBarHadFocus) activity.webView.requestFocus()
        activity.updateSoftkeys()
    }

    /**
     * Replaces the failed load with the keypad-friendly error page
     * (WEB-01) and arms the Retry softkey: Center reloads the
     * address that failed, Back leaves for the previous page, and
     * the failed load is never written to history. Moved here
     * from BrowserActivity (slice 202) for its size limit; the
     * activity delegates.
     */
    fun showErrorPage(
        url: String,
        title: String,
        detail: String,
    ) {
        // Every caller funnels here — load, HTTP, and SSL
        // errors, the redirect loop, renderer recovery — so
        // the gone-browser guard lives here once: a failure
        // landing after Joe left paints nothing and arms no
        // Retry. The SSL handler's cancel stays unconditional
        // in the activity, before this call.
        if (!BrowserErrorPage.shouldShow(activity.isFinishing || activity.isDestroyed)) return
        activity.errorUrl = url
        activity.tvTitle.text = title
        val html = BrowserErrorPage.htmlFor(url, title, detail, activity.getString(R.string.browser_error_retry_hint))
        activity.webView.loadDataWithBaseURL(url, html, "text/html", "utf-8", null)
        activity.updateSoftkeys()
    }

    /**
     * Plain-language detail for a load failure (WEB-01): the
     * WebView's error codes are net::ERR_* jargon, so the page
     * names the likeliest cause instead — an unfindable address, a
     * dead connection, or a generic failure.
     */
    fun errorDetailFor(errorCode: Int): String =
        when (errorCode) {
            WebViewClient.ERROR_HOST_LOOKUP -> activity.getString(R.string.browser_error_host_detail)
            WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_IO ->
                activity.getString(R.string.browser_error_connection_detail)
            else -> activity.getString(R.string.browser_error_load_detail)
        }
}
