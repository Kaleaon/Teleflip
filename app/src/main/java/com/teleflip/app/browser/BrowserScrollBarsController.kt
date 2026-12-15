package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser scroll bars, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default on, the platform
 * default TeleFlip has always shipped) is applied
 * to this session's [WebView] at construction —
 * before any page loads — and each menu tap flips
 * it and persists it. No reload: the bars are a
 * view property, so the change shows on the page
 * being read straight away.
 *
 * A mini-app session ([allowScrollBarsToggle]
 * false) always keeps them on and never shows the
 * entry, so a mini app keeps the exact appearance
 * it shipped with whatever the stored choice says.
 */
class BrowserScrollBarsController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowScrollBarsToggle: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Boolean =
        BrowserScrollBars.effective(
            BrowserStorage.isScrollBarsEnabled(context),
            allowScrollBarsToggle,
        )

    fun toggle() {
        if (!allowScrollBarsToggle) return
        val enabled = !current()
        BrowserStorage.setScrollBarsEnabled(context, enabled)
        apply(enabled)
        announce(BrowserScrollBars.announcement(enabled))
    }

    /** The scroll-bars entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowScrollBarsToggle) return
        options.add(MenuOption(options.size + 1, BrowserScrollBars.menuLabel(current())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.isVerticalScrollBarEnabled = enabled
        webView.isHorizontalScrollBarEnabled = enabled
    }
}
