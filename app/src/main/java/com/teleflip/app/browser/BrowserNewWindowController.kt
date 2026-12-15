// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.os.Message
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.teleflip.app.R
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * New windows (target=_blank links, window.open),
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers].
 *
 * Multi-window support was never turned on and no
 * onCreateWindow handler existed, so a new-window
 * link did nothing at all — and the pop-up windows
 * choice could not work either, because the platform
 * only asks for a window once multi-window support
 * is on. Automatic opens stay governed by that
 * choice (off by default, never on in mini-apps);
 * a window that is allowed to open, or one Joe
 * tapped for, loads in this window instead of a
 * second one, and Back returns to the opener.
 *
 * The platform hands over a throwaway WebView to
 * receive the new window's first navigation. That
 * navigation is captured, never loaded there: the
 * address is decided by [BrowserNewWindow] and the
 * throwaway is destroyed. One pending window at a
 * time — a second request replaces the first, whose
 * opener gets no window rather than a stacked one.
 * A page that opens about:blank and writes into it
 * without ever navigating shows nothing here; its
 * content lived only in the throwaway.
 *
 * window.close() on the page Joe is looking at goes
 * Back to the opener when there is one, which is
 * where a sign-in or payment window closing itself
 * means to land him.
 */
class BrowserNewWindowController(
    private val webView: WebView,
    private val activity: Activity,
    private val announce: (String) -> Unit,
) {
    private var pending: WebView? = null

    init {
        webView.settings.setSupportMultipleWindows(true)
    }

    /** A page asked for a new window: capture its address, load it here. */
    fun onCreateWindow(resultMsg: Message): Boolean {
        discardPending()
        val capture =
            WebView(activity).apply {
                webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            captureAddress(request.url.toString())
                            return true
                        }

                        override fun onPageStarted(
                            view: WebView,
                            url: String?,
                            favicon: android.graphics.Bitmap?,
                        ) {
                            captureAddress(url)
                        }
                    }
            }
        pending = capture
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        transport.webView = capture
        resultMsg.sendToTarget()
        return true
    }

    /** The page closed itself: Back to the opener, when there is one. */
    fun onCloseWindow() {
        if (!webView.canGoBack()) return
        webView.goBack()
        announce(activity.getString(R.string.browser_new_window_closed))
    }

    /** Decide one address the pending window asked for. */
    private fun captureAddress(url: String?) {
        if (pending == null) return
        val address = url?.trim().orEmpty()
        when (BrowserNewWindow.actionFor(address)) {
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS -> Unit
            BrowserNewWindow.Action.LOAD_IN_PLACE -> {
                discardPending()
                webView.loadUrl(address)
                announce(activity.getString(R.string.browser_new_window_opened))
            }
            BrowserNewWindow.Action.OPEN_EXTERNALLY -> {
                discardPending()
                openExternally(activity, address)
            }
            BrowserNewWindow.Action.BLOCK -> {
                discardPending()
                StatusMessageDispatcher.showStatus(
                    activity,
                    activity.getString(R.string.browser_new_window_unsupported),
                    isError = true,
                )
            }
        }
    }

    /** Destroy the throwaway window, if one is still pending. */
    private fun discardPending() {
        // Deferred past the capture's own callback: a
        // WebView is not destroyed from inside itself.
        val old = pending ?: return
        pending = null
        webView.post {
            old.stopLoading()
            old.destroy()
        }
    }
}
