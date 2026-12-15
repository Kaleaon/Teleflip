package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser default font size (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default 16, the platform default
 * TeleFlip has always shipped) is applied to this
 * session's [WebView] at construction — before any page
 * loads — and each menu tap cycles to the next step,
 * persists it, and reloads the page so text with no
 * declared size is re-laid-out at the new base size.
 *
 * A mini-app session ([allowFontSizeChoice] false)
 * always keeps the default and never shows the entry,
 * so a mini app keeps the exact behaviour it shipped
 * with whatever the stored choice says.
 */
class BrowserDefaultFontSizeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowFontSizeChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserDefaultFontSize.effective(
            BrowserStorage.getDefaultFontSize(context),
            allowFontSizeChoice,
        )

    fun cycle() {
        if (!allowFontSizeChoice) return
        val size = BrowserDefaultFontSize.next(current())
        BrowserStorage.setDefaultFontSize(context, size)
        apply(size)
        webView.reload()
        announce(BrowserDefaultFontSize.announcement(size))
    }

    /** The default font size entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFontSizeChoice) return
        options.add(MenuOption(options.size + 1, BrowserDefaultFontSize.menuLabel(current())) { cycle() })
    }

    private fun apply(size: Int) {
        webView.settings.defaultFontSize = size
    }
}
