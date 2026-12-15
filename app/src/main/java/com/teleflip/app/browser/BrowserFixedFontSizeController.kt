package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser fixed font size (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default 13, the platform
 * default TeleFlip has always shipped) is applied to
 * this session's [WebView] at construction — before
 * any page loads — and each menu tap cycles to the
 * next step, persists it, and reloads the page so
 * monospace text with no declared size is re-laid-out
 * at the new fixed size.
 *
 * A mini-app session ([allowFixedSizeChoice] false)
 * always keeps the default and never shows the entry,
 * so a mini app keeps the exact behaviour it shipped
 * with whatever the stored choice says.
 */
class BrowserFixedFontSizeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowFixedSizeChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserFixedFontSize.effective(
            BrowserStorage.getFixedFontSize(context),
            allowFixedSizeChoice,
        )

    fun cycle() {
        if (!allowFixedSizeChoice) return
        val size = BrowserFixedFontSize.next(current())
        BrowserStorage.setFixedFontSize(context, size)
        apply(size)
        webView.reload()
        announce(BrowserFixedFontSize.announcement(size))
    }

    /** The fixed font size entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFixedSizeChoice) return
        options.add(MenuOption(options.size + 1, BrowserFixedFontSize.menuLabel(current())) { cycle() })
    }

    private fun apply(size: Int) {
        webView.settings.defaultFixedFontSize = size
    }
}
