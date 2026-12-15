package com.teleflip.app.browser

import android.content.Context
import android.view.View
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser scroll-bar side, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default right, the
 * platform default TeleFlip has always shipped)
 * is applied to this session's [WebView] at
 * construction — before any page loads — and
 * each menu tap cycles to the other side and
 * persists it. No reload: scroll-bar position is
 * a view property, so the change shows on the
 * page being read straight away.
 *
 * A mini-app session ([allowSideChoice] false)
 * always keeps the default and never shows the
 * entry, so a mini app keeps the exact appearance
 * it shipped with whatever the stored choice says.
 */
class BrowserScrollBarSideController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowSideChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): String =
        BrowserScrollBarSide.effective(
            BrowserStorage.getScrollBarSide(context),
            allowSideChoice,
        )

    fun cycle() {
        if (!allowSideChoice) return
        val side = BrowserScrollBarSide.next(current())
        BrowserStorage.setScrollBarSide(context, side)
        apply(side)
        announce(BrowserScrollBarSide.announcement(side))
    }

    /** The scroll-bar side entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowSideChoice) return
        options.add(MenuOption(options.size + 1, BrowserScrollBarSide.menuLabel(current())) { cycle() })
    }

    private fun apply(side: String) {
        webView.verticalScrollbarPosition =
            when (BrowserScrollBarSide.sanitize(side)) {
                "left" -> View.SCROLLBAR_POSITION_LEFT
                else -> View.SCROLLBAR_POSITION_RIGHT
            }
    }
}
