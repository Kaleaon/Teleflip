package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser fixed font family (Via-browser parity),
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode
 * entries.
 *
 * The persisted choice (default monospace, the
 * platform default TeleFlip has always shipped) is
 * applied to this session's [WebView] at
 * construction — before any page loads — and each
 * menu tap cycles to the next family, persists it,
 * and reloads the page so fixed-width text is
 * re-laid-out in the new family.
 *
 * A mini-app session ([allowFamilyChoice] false)
 * always keeps the default and never shows the
 * entry, so a mini app keeps the exact behaviour it
 * shipped with whatever the stored choice says.
 */
class BrowserFixedFontFamilyController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowFamilyChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): String =
        BrowserFixedFontFamily.effective(
            BrowserStorage.getFixedFontFamily(context),
            allowFamilyChoice,
        )

    fun cycle() {
        if (!allowFamilyChoice) return
        val family = BrowserFixedFontFamily.next(current())
        BrowserStorage.setFixedFontFamily(context, family)
        apply(family)
        webView.reload()
        announce(BrowserFixedFontFamily.announcement(family))
    }

    /** The fixed font family entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFamilyChoice) return
        options.add(MenuOption(options.size + 1, BrowserFixedFontFamily.menuLabel(current())) { cycle() })
    }

    private fun apply(family: String) {
        webView.settings.fixedFontFamily = family
    }
}
