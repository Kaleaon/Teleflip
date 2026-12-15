package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser keep-screen-on (Via-browser parity), owned
 * outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default off) is applied to the
 * WebView itself at construction — [android.view.View]
 * keepScreenOn holds the screen awake while the browser
 * is in front, and closing the browser releases it with
 * the view, so nothing outlives the session. Toggling
 * applies immediately, no reload: the page being read
 * stays exactly where it is.
 *
 * Mini-app sessions never get the toggle and never hold
 * the screen ([allowKeepScreenOn] false), whatever the
 * stored choice says.
 */
class BrowserKeepScreenOnController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowKeepScreenOn: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean = BrowserKeepScreenOn.effective(BrowserStorage.isKeepScreenOnEnabled(context), allowKeepScreenOn)

    fun toggle() {
        if (!allowKeepScreenOn) return
        val enabled = !isEnabled()
        BrowserStorage.setKeepScreenOnEnabled(context, enabled)
        apply(enabled)
        announce(BrowserKeepScreenOn.announcement(enabled))
    }

    /** The keep-screen-on entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowKeepScreenOn) return
        options.add(MenuOption(options.size + 1, BrowserKeepScreenOn.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.keepScreenOn = enabled
    }
}
