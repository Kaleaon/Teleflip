package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser offline mode (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default off, the behaviour
 * TeleFlip has always shipped) is applied to this
 * session's [WebView] at construction — before any page
 * loads — and on toggle, then the page reloads so it is
 * re-decided under the new setting: served from cache
 * while offline, fetched fresh once back online.
 *
 * A mini-app session ([allowOfflineToggle] false) never
 * enables offline mode and never shows the toggle, so a
 * mini app keeps its network whatever the stored choice
 * says.
 */
class BrowserOfflineModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowOfflineToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserOfflineMode.effective(
            BrowserStorage.isOfflineModeEnabled(context),
            allowOfflineToggle,
        )

    fun toggle() {
        if (!allowOfflineToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setOfflineModeEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserOfflineMode.announcement(enabled))
    }

    /** The offline mode entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowOfflineToggle) return
        options.add(MenuOption(options.size + 1, BrowserOfflineMode.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.blockNetworkLoads = enabled
    }
}
