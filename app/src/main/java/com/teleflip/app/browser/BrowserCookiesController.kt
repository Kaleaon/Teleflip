package com.teleflip.app.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser allow-cookies (Via-browser parity), owned
 * outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default on) is applied at
 * construction and on toggle, then the page reloads so it
 * re-renders under the new setting. Existing cookies are
 * not deleted by turning acceptance off — that is what
 * clear browsing data is for; sites simply stop reading
 * and writing them until it is back on.
 *
 * [CookieManager] is a process-wide singleton, so the
 * construction-time apply matters for mini-apps too: a
 * mini-app session ([allowCookiesToggle] false) always
 * re-enables acceptance and never shows the toggle, so a
 * cookies-off browser choice cannot leak into a mini app
 * and break its sign-in. The next regular browser session
 * re-applies the stored choice.
 */
class BrowserCookiesController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowCookiesToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean = BrowserCookies.effective(BrowserStorage.isCookiesEnabled(context), allowCookiesToggle)

    fun toggle() {
        if (!allowCookiesToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setCookiesEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserCookies.announcement(enabled))
    }

    /** The cookies entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowCookiesToggle) return
        options.add(MenuOption(options.size + 1, BrowserCookies.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        CookieManager.getInstance().setAcceptCookie(enabled)
    }
}
