package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser scroll-bar fading, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default on, the platform
 * default TeleFlip has always shipped) is applied
 * to this session's [WebView] at construction —
 * before any page loads — and each menu tap flips
 * it and persists it. No reload: scroll-bar
 * fading is a view property, so the change shows
 * on the page being read straight away.
 *
 * A mini-app session ([allowFadingToggle] false)
 * always keeps fading on and never shows the
 * entry, so a mini app keeps the exact appearance
 * it shipped with whatever the stored choice says.
 */
class BrowserScrollBarFadingController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowFadingToggle: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Boolean =
        BrowserScrollBarFading.effective(
            BrowserStorage.isScrollBarFadingEnabled(context),
            allowFadingToggle,
        )

    fun toggle() {
        if (!allowFadingToggle) return
        val enabled = !current()
        BrowserStorage.setScrollBarFadingEnabled(context, enabled)
        apply(enabled)
        announce(BrowserScrollBarFading.announcement(enabled))
    }

    /** The scroll-bar fading entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFadingToggle) return
        options.add(MenuOption(options.size + 1, BrowserScrollBarFading.menuLabel(current())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.isScrollbarFadingEnabled = enabled
    }
}
