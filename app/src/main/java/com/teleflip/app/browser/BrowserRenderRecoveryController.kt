// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.WebView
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
        activity.linkCollectToken++
        activity.readerMode = false
        activity.controller.forceScrollMode()
        activity.currentTitle = ""
        activity.tvProgress.text = ""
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
                activity.showErrorPage(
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
}
