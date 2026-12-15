package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser media autoplay (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default off, the platform
 * default TeleFlip has always shipped) is applied to
 * this session's [WebView] at construction — before any
 * page loads — and on toggle, then the page reloads so
 * the site re-renders under the new setting. Media
 * already playing is not stopped by turning autoplay
 * off; the reload is what applies it.
 *
 * A mini-app session ([allowMediaAutoplayToggle] false)
 * never enables autoplay and never shows the toggle, so
 * opening a mini app cannot start sound Joe did not ask
 * for.
 */
class BrowserMediaAutoplayController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowMediaAutoplayToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserMediaAutoplay.effective(
            BrowserStorage.isMediaAutoplayEnabled(context),
            allowMediaAutoplayToggle,
        )

    fun toggle() {
        if (!allowMediaAutoplayToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setMediaAutoplayEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserMediaAutoplay.announcement(enabled))
    }

    /** The media autoplay entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowMediaAutoplayToggle) return
        options.add(MenuOption(options.size + 1, BrowserMediaAutoplay.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.mediaPlaybackRequiresUserGesture = !enabled
    }
}
