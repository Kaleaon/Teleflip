package com.teleflip.app.browser

import android.content.Context
import android.view.View
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser scroll-bar style, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default inside-overlay,
 * the platform default TeleFlip has always
 * shipped) is applied to this session's [WebView]
 * at construction — before any page loads — and
 * each menu tap cycles to the next style and
 * persists it. No reload: scroll-bar style is a
 * view property, so the change shows on the page
 * being read straight away.
 *
 * A mini-app session ([allowStyleChoice] false)
 * always keeps the default and never shows the
 * entry, so a mini app keeps the exact appearance
 * it shipped with whatever the stored choice says.
 */
class BrowserScrollBarStyleController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowStyleChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): String =
        BrowserScrollBarStyle.effective(
            BrowserStorage.getScrollBarStyle(context),
            allowStyleChoice,
        )

    fun cycle() {
        if (!allowStyleChoice) return
        val style = BrowserScrollBarStyle.next(current())
        BrowserStorage.setScrollBarStyle(context, style)
        apply(style)
        announce(BrowserScrollBarStyle.announcement(style))
    }

    /** The scroll-bar style entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowStyleChoice) return
        options.add(MenuOption(options.size + 1, BrowserScrollBarStyle.menuLabel(current())) { cycle() })
    }

    private fun apply(style: String) {
        webView.scrollBarStyle =
            when (BrowserScrollBarStyle.sanitize(style)) {
                "inside-inset" -> View.SCROLLBARS_INSIDE_INSET
                "outside-overlay" -> View.SCROLLBARS_OUTSIDE_OVERLAY
                "outside-inset" -> View.SCROLLBARS_OUTSIDE_INSET
                else -> View.SCROLLBARS_INSIDE_OVERLAY
            }
    }
}
