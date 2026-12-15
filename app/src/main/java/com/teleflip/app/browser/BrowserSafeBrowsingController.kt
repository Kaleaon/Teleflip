package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser safe browsing (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default on, the platform
 * default TeleFlip has always shipped) is applied to
 * this session's [WebView] at construction — before any
 * page loads — and on toggle, then the page reloads so
 * it is re-checked under the new setting.
 *
 * A mini-app session ([allowSafeBrowsingToggle] false)
 * always keeps safe browsing on and never shows the
 * toggle, so a mini app's links stay checked whatever
 * the stored choice says.
 */
class BrowserSafeBrowsingController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowSafeBrowsingToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserSafeBrowsing.effective(
            BrowserStorage.isSafeBrowsingEnabled(context),
            allowSafeBrowsingToggle,
        )

    fun toggle() {
        if (!allowSafeBrowsingToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setSafeBrowsingEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserSafeBrowsing.announcement(enabled))
    }

    /** The safe browsing entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowSafeBrowsingToggle) return
        options.add(MenuOption(options.size + 1, BrowserSafeBrowsing.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.safeBrowsingEnabled = enabled
    }
}
