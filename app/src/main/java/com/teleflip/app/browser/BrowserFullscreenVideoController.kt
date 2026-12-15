// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import com.teleflip.app.R

/**
 * Fullscreen video (WebChromeClient custom views),
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers].
 *
 * No onShowCustomView handler was installed, so a
 * video's fullscreen button did nothing at all. The
 * custom view now fills the page area — the title,
 * address bar, and softkey bar stay, so Back is
 * always labelled and reachable on the keypad — and
 * the WebView hides behind it. Back leaves
 * fullscreen first (see [BrowserFullscreenVideo]);
 * the page's own exit reports through
 * onHideCustomView and lands in the same teardown.
 * State is cleared before the platform callback
 * runs, so the callback is answered exactly once
 * even when it re-enters the hide path. Mini-apps
 * get the same fullscreen: a video is a video.
 */
class BrowserFullscreenVideoController(
    private val activity: Activity,
    private val container: FrameLayout,
    private val webView: WebView,
    private val announce: (String) -> Unit,
    private val onFullscreenChanged: () -> Unit,
) {
    private var customView: View? = null
    private var callback: WebChromeClient.CustomViewCallback? = null

    /** Whether a fullscreen view is showing right now. */
    val isShowing: Boolean get() = customView != null

    /** A page asked for fullscreen: show its view over the page. */
    fun onShowCustomView(
        view: View,
        viewCallback: WebChromeClient.CustomViewCallback,
    ) {
        when (BrowserFullscreenVideo.showAction(isShowing)) {
            BrowserFullscreenVideo.ShowAction.REFUSE_ALREADY_SHOWING -> {
                viewCallback.onCustomViewHidden()
                return
            }
            BrowserFullscreenVideo.ShowAction.SHOW -> Unit
        }
        (view.parent as? ViewGroup)?.removeView(view)
        view.setBackgroundColor(Color.BLACK)
        container.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        customView = view
        callback = viewCallback
        webView.visibility = View.GONE
        view.isFocusable = true
        view.requestFocus()
        announce(activity.getString(R.string.browser_fullscreen_on))
        onFullscreenChanged()
    }

    /** The page left fullscreen itself: take its view down. */
    fun onHideCustomView() {
        hide(notifyCallback = true, announceExit = true)
    }

    /** Back while fullscreen leaves fullscreen; true when it did. */
    fun exitForBack(): Boolean =
        BrowserFullscreenVideo.backExitsFullscreen(isShowing) &&
            hide(notifyCallback = true, announceExit = true)

    /**
     * The WebView is being torn down or rebuilt (renderer
     * death): take the view down without answering a
     * callback into a WebView that is going away, so the
     * dead fullscreen view cannot cover the fresh page.
     */
    fun destroy() {
        hide(notifyCallback = false, announceExit = false)
    }

    /** Take the fullscreen view down once; true when one was up. */
    private fun hide(
        notifyCallback: Boolean,
        announceExit: Boolean,
    ): Boolean {
        if (!BrowserFullscreenVideo.shouldHide(isShowing)) return false
        val view = customView
        val viewCallback = callback
        customView = null
        callback = null
        if (view != null) container.removeView(view)
        webView.visibility = View.VISIBLE
        webView.requestFocus()
        if (notifyCallback) viewCallback?.onCustomViewHidden()
        if (announceExit) announce(activity.getString(R.string.browser_fullscreen_off))
        onFullscreenChanged()
        return true
    }
}
