package com.teleflip.app.browser

import android.webkit.WebSettings
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser private mode (Via-browser parity), owned outside
 * [BrowserActivity] behind [BrowserModeControllers] like the
 * other mode entries.
 *
 * Session-only by design: it starts off every time the browser
 * opens, so Joe never browses unrecorded by accident days
 * after toggling it. While on, [BrowserPrivateMode] keeps
 * visited pages out of history and the WebView cache is
 * bypassed (LOAD_NO_CACHE); toggling reloads so the current
 * page re-renders under the new setting. Cookies and site
 * storage stay shared — see [BrowserPrivateMode].
 *
 * Mini-app sessions never get the toggle: a mini app's pages
 * are already kept out of history ([allowPrivateMode] false).
 */
class BrowserPrivateModeController(
    private val webView: WebView,
    private val announce: (String) -> Unit,
    private val allowPrivateMode: Boolean = true,
) {
    var isPrivateMode: Boolean = false
        private set

    fun shouldRecordHistory(miniAppSession: Boolean): Boolean = BrowserPrivateMode.shouldRecordHistory(isPrivateMode, miniAppSession)

    fun toggle() {
        if (!allowPrivateMode) return
        isPrivateMode = !isPrivateMode
        apply(isPrivateMode)
        webView.reload()
        announce(
            if (isPrivateMode) {
                "Private on: history and cache off"
            } else {
                "Private off"
            },
        )
    }

    /** The private-mode entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowPrivateMode) return
        options.add(
            MenuOption(options.size + 1, if (isPrivateMode) "🕶 Private: on" else "🕶 Private: off") {
                toggle()
            },
        )
    }

    private fun apply(privateMode: Boolean) {
        webView.settings.cacheMode =
            if (BrowserPrivateMode.cacheEnabledFor(privateMode)) {
                WebSettings.LOAD_DEFAULT
            } else {
                WebSettings.LOAD_NO_CACHE
            }
    }
}
