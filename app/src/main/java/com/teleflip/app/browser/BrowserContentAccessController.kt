package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser content access (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default on, the platform default
 * TeleFlip has always shipped) is applied to this
 * session's [WebView] at construction — before any page
 * loads — and on toggle, then the page reloads so its
 * `content://` addresses are re-decided under the new
 * setting: loadable from other apps' published data while
 * on, blocked while off.
 *
 * A mini-app session ([allowContentAccessToggle] false)
 * always keeps content access on and never shows the
 * toggle, so a mini app keeps the exact behaviour it
 * shipped with whatever the stored choice says.
 */
class BrowserContentAccessController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowContentAccessToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserContentAccess.effective(
            BrowserStorage.isContentAccessEnabled(context),
            allowContentAccessToggle,
        )

    fun toggle() {
        if (!allowContentAccessToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setContentAccessEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserContentAccess.announcement(enabled))
    }

    /** The content access entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowContentAccessToggle) return
        options.add(MenuOption(options.size + 1, BrowserContentAccess.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.allowContentAccess = enabled
    }
}
