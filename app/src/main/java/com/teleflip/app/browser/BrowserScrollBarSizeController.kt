package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser scroll-bar size, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The size this session's [WebView] shipped with
 * is captured before anything is applied, because
 * the platform default is a themed dimension, not
 * one number: the persisted choice (default
 * [BrowserScrollBarSize.DEFAULT_SIZE_DP]) restores
 * that captured pixel size exactly, and the wider
 * steps apply their dp at this display's density.
 * Applied at construction — before any page loads —
 * and each menu tap cycles it and persists it. No
 * reload: the scroll-bar size is a view property,
 * so the change shows on the page being read
 * straight away.
 *
 * A mini-app session ([allowSizeChoice] false)
 * always keeps the shipped size and never shows
 * the entry, so a mini app keeps the exact
 * appearance it shipped with whatever the stored
 * choice says.
 */
class BrowserScrollBarSizeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowSizeChoice: Boolean = true,
) {
    private val defaultSizePx: Int = webView.scrollBarSize

    init {
        apply(current())
    }

    fun current(): Int =
        BrowserScrollBarSize.effective(
            BrowserStorage.scrollBarSizeDp(context),
            allowSizeChoice,
        )

    fun cycle() {
        if (!allowSizeChoice) return
        val sizeDp = BrowserScrollBarSize.next(current())
        BrowserStorage.setScrollBarSizeDp(context, sizeDp)
        apply(sizeDp)
        announce(BrowserScrollBarSize.announcement(sizeDp))
    }

    /** The size entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowSizeChoice) return
        options.add(MenuOption(options.size + 1, BrowserScrollBarSize.menuLabel(current())) { cycle() })
    }

    private fun apply(sizeDp: Int) {
        webView.scrollBarSize =
            BrowserScrollBarSize.sizePx(
                sizeDp,
                context.resources.displayMetrics.density,
                defaultSizePx,
            )
    }
}
