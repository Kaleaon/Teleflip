package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser minimum font size (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default 8, the platform default
 * TeleFlip has always shipped) is applied to this
 * session's [WebView] at construction — before any page
 * loads — and each menu tap cycles to the next step,
 * persists it, and reloads the page so text below the
 * new floor is re-laid-out at the floor size.
 *
 * A mini-app session ([allowMinFontChoice] false)
 * always keeps the default and never shows the entry,
 * so a mini app keeps the exact behaviour it shipped
 * with whatever the stored choice says.
 */
class BrowserMinFontSizeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowMinFontChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserMinFontSize.effective(
            BrowserStorage.getMinFontSize(context),
            allowMinFontChoice,
        )

    fun cycle() {
        if (!allowMinFontChoice) return
        val size = BrowserMinFontSize.next(current())
        BrowserStorage.setMinFontSize(context, size)
        apply(size)
        webView.reload()
        announce(BrowserMinFontSize.announcement(size))
    }

    /** The minimum font size entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowMinFontChoice) return
        options.add(MenuOption(options.size + 1, BrowserMinFontSize.menuLabel(current())) { cycle() })
    }

    private fun apply(size: Int) {
        webView.settings.minimumFontSize = size
    }
}
