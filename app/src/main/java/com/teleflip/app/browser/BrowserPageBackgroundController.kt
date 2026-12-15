package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser page-background choice, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default
 * [BrowserPageBackground.WHITE], the platform
 * background TeleFlip has always shipped) is
 * applied to this session's [WebView] at
 * construction — before any page loads, so the
 * first load already sits on the chosen colour
 * instead of flashing white — and each menu tap
 * cycles it and persists it. No reload: the
 * background only shows before and behind the
 * page, so the page being read keeps its place
 * and a page painting its own background is
 * untouched either way.
 *
 * A mini-app session ([allowBackgroundChoice]
 * false) always keeps white and never shows the
 * entry, so a mini app renders exactly as it
 * shipped whatever the stored choice says.
 */
class BrowserPageBackgroundController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowBackgroundChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserPageBackground.effective(
            BrowserStorage.pageBackgroundColour(context),
            allowBackgroundChoice,
        )

    fun cycle() {
        if (!allowBackgroundChoice) return
        val colour = BrowserPageBackground.next(current())
        BrowserStorage.setPageBackgroundColour(context, colour)
        apply(colour)
        announce(BrowserPageBackground.announcement(colour))
    }

    /** The page-background entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowBackgroundChoice) return
        options.add(MenuOption(options.size + 1, BrowserPageBackground.menuLabel(current())) { cycle() })
    }

    private fun apply(colour: Int) {
        webView.setBackgroundColor(BrowserPageBackground.sanitize(colour))
    }
}
