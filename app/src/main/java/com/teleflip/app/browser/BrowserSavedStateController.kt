// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.os.Bundle
import android.webkit.WebView

/**
 * Saving and restoring the page stack across
 * process death, owned outside
 * [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers. The decisions live in
 * [BrowserSavedState]; this only moves the
 * bundles.
 */
class BrowserSavedStateController(
    private val webView: WebView,
    private val privateModeUsed: () -> Boolean,
) {
    /**
     * The Activity is saving its state: keep
     * the back-forward stack, or the failed
     * address when the error page is showing,
     * unless this session must not save.
     */
    fun save(
        outState: Bundle,
        miniAppSession: Boolean,
        errorUrl: String?,
    ) {
        if (!BrowserSavedState.shouldSave(miniAppSession, privateModeUsed())) return
        if (BrowserSavedState.isRetryableErrorUrl(errorUrl)) {
            outState.putString(KEY_ERROR_URL, errorUrl)
            return
        }
        val webViewState = Bundle()
        webView.saveState(webViewState)
        outState.putBundle(KEY_WEBVIEW_STATE, webViewState)
    }

    /**
     * The Activity was recreated: restore the
     * stack, or retry the failed address;
     * true when either happened, so the caller
     * does not also load the opening link. A
     * stack the WebView refuses falls back to
     * the opening link like no state at all.
     */
    fun restore(
        savedState: Bundle?,
        miniAppSession: Boolean,
        loadPage: (String) -> Unit,
    ): Boolean {
        val errorUrl = savedState?.getString(KEY_ERROR_URL)
        val webViewState = savedState?.getBundle(KEY_WEBVIEW_STATE)
        return when (BrowserSavedState.restoreAction(miniAppSession, webViewState != null, errorUrl)) {
            BrowserSavedState.RestoreAction.LOAD_START -> false
            BrowserSavedState.RestoreAction.RETRY_ERROR -> {
                errorUrl?.let(loadPage)
                errorUrl != null
            }
            BrowserSavedState.RestoreAction.RESTORE_STACK ->
                webViewState != null && webView.restoreState(webViewState) != null
        }
    }

    private companion object {
        const val KEY_WEBVIEW_STATE = "com.teleflip.app.browser.WEBVIEW_STATE"
        const val KEY_ERROR_URL = "com.teleflip.app.browser.ERROR_URL"
    }
}
