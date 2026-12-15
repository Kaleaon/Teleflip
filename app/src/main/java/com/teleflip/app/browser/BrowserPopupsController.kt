package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser pop-up windows (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default off, the behaviour
 * TeleFlip has always shipped) is applied to this
 * session's [WebView] at construction — before any page
 * loads — and on toggle, then the page reloads so its
 * scripts are re-decided under the new setting: allowed
 * to open their sign-in or payment window while on,
 * blocked from opening windows by themselves while off.
 *
 * A mini-app session ([allowPopupsToggle] false) never
 * enables pop-ups and never shows the toggle, so a mini
 * app's scripts cannot open windows whatever the stored
 * choice says.
 */
class BrowserPopupsController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowPopupsToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserPopups.effective(
            BrowserStorage.isPopupsEnabled(context),
            allowPopupsToggle,
        )

    fun toggle() {
        if (!allowPopupsToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setPopupsEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserPopups.announcement(enabled))
    }

    /** The pop-up windows entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowPopupsToggle) return
        options.add(MenuOption(options.size + 1, BrowserPopups.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.javaScriptCanOpenWindowsAutomatically = enabled
    }
}
