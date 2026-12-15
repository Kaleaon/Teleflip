package com.teleflip.app.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser third-party cookies (Via-browser parity),
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default off, the platform
 * default) is applied to this session's [WebView] at
 * construction and on toggle, then the page reloads so
 * embedded content re-renders under the new setting.
 * Existing third-party cookies are not deleted by
 * turning acceptance off — that is what clear browsing
 * data is for; embedded sites simply stop reading and
 * writing them until it is back on.
 *
 * Unlike first-party acceptance, this setting is
 * per-WebView, so a mini-app session
 * ([allowThirdPartyCookiesToggle] false) simply never
 * turns it on and never shows the toggle: the browser's
 * choice cannot leak into a mini app either way.
 */
class BrowserThirdPartyCookiesController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowThirdPartyCookiesToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserThirdPartyCookies.effective(
            BrowserStorage.isThirdPartyCookiesEnabled(context),
            allowThirdPartyCookiesToggle,
        )

    fun toggle() {
        if (!allowThirdPartyCookiesToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setThirdPartyCookiesEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserThirdPartyCookies.announcement(enabled))
    }

    /** The third-party cookies entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowThirdPartyCookiesToggle) return
        options.add(MenuOption(options.size + 1, BrowserThirdPartyCookies.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, enabled)
    }
}
