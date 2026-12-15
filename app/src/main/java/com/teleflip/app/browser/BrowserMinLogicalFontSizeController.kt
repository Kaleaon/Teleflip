package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser minimum logical font size (Via-browser
 * parity), owned outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode
 * entries.
 *
 * The persisted choice (default 8, the platform
 * default TeleFlip has always shipped) is applied to
 * this session's [WebView] at construction — before
 * any page loads — and each menu tap cycles to the
 * next step, persists it, and reloads the page so
 * relative-sized text is re-laid-out at the new
 * floor.
 *
 * A mini-app session ([allowMinLogicalChoice] false)
 * always keeps the default and never shows the
 * entry, so a mini app keeps the exact behaviour it
 * shipped with whatever the stored choice says.
 */
class BrowserMinLogicalFontSizeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowMinLogicalChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserMinLogicalFontSize.effective(
            BrowserStorage.getMinLogicalFontSize(context),
            allowMinLogicalChoice,
        )

    fun cycle() {
        if (!allowMinLogicalChoice) return
        val size = BrowserMinLogicalFontSize.next(current())
        BrowserStorage.setMinLogicalFontSize(context, size)
        apply(size)
        webView.reload()
        announce(BrowserMinLogicalFontSize.announcement(size))
    }

    /** The minimum logical font size entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowMinLogicalChoice) return
        options.add(MenuOption(options.size + 1, BrowserMinLogicalFontSize.menuLabel(current())) { cycle() })
    }

    private fun apply(size: Int) {
        webView.settings.minimumLogicalFontSize = size
    }
}
