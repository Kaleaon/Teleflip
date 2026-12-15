package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser cursive font family (Via-browser parity),
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode
 * entries.
 *
 * The persisted choice (default cursive, the platform
 * default TeleFlip has always shipped) is applied
 * to this session's [WebView] at construction —
 * before any page loads — and each menu tap cycles
 * to the next family, persists it, and reloads the
 * page so cursive text is re-laid-out in the new
 * family.
 *
 * A mini-app session ([allowFamilyChoice] false)
 * always keeps the default and never shows the
 * entry, so a mini app keeps the exact behaviour it
 * shipped with whatever the stored choice says.
 */
class BrowserCursiveFontFamilyController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowFamilyChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): String =
        BrowserCursiveFontFamily.effective(
            BrowserStorage.getCursiveFontFamily(context),
            allowFamilyChoice,
        )

    fun cycle() {
        if (!allowFamilyChoice) return
        val family = BrowserCursiveFontFamily.next(current())
        BrowserStorage.setCursiveFontFamily(context, family)
        apply(family)
        webView.reload()
        announce(BrowserCursiveFontFamily.announcement(family))
    }

    /** The cursive font family entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFamilyChoice) return
        options.add(MenuOption(options.size + 1, BrowserCursiveFontFamily.menuLabel(current())) { cycle() })
    }

    private fun apply(family: String) {
        webView.settings.cursiveFontFamily = family
    }
}
