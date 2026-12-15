package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser DOM storage (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default on, the behaviour
 * TeleFlip has always shipped) is applied to this
 * session's [WebView] at construction — overriding the
 * Activity's default-on setting before any page loads —
 * and on toggle, then the page reloads so the site
 * re-renders under the new setting. Existing stored
 * data is not deleted by turning storage off — that is
 * what clear browsing data is for; sites simply stop
 * reading and writing it until it is back on.
 *
 * A mini-app session ([allowDomStorageToggle] false)
 * always enables DOM storage and never shows the
 * toggle, so the browser's privacy choice cannot break
 * a mini app that expects its storage.
 */
class BrowserDomStorageController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowDomStorageToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserDomStorage.effective(
            BrowserStorage.isDomStorageEnabled(context),
            allowDomStorageToggle,
        )

    fun toggle() {
        if (!allowDomStorageToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setDomStorageEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserDomStorage.announcement(enabled))
    }

    /** The DOM storage entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowDomStorageToggle) return
        options.add(MenuOption(options.size + 1, BrowserDomStorage.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.domStorageEnabled = enabled
    }
}
