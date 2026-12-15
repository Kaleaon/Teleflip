package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser scroll-bar fade delay, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default
 * [BrowserScrollBarFadeDelay.DEFAULT_DELAY_MS], the
 * platform default TeleFlip has always shipped) is
 * applied to this session's [WebView] at
 * construction — before any page loads — and each
 * menu tap cycles it and persists it. No reload:
 * the fade delay is a view property, so the change
 * shows on the page being read straight away.
 *
 * A mini-app session ([allowDelayChoice] false)
 * always keeps the default delay and never shows
 * the entry, so a mini app keeps the exact
 * appearance it shipped with whatever the stored
 * choice says.
 */
class BrowserScrollBarFadeDelayController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowDelayChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserScrollBarFadeDelay.effective(
            BrowserStorage.scrollBarFadeDelayMs(context),
            allowDelayChoice,
        )

    fun cycle() {
        if (!allowDelayChoice) return
        val delayMs = BrowserScrollBarFadeDelay.next(current())
        BrowserStorage.setScrollBarFadeDelayMs(context, delayMs)
        apply(delayMs)
        announce(BrowserScrollBarFadeDelay.announcement(delayMs))
    }

    /** The fade-delay entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowDelayChoice) return
        options.add(MenuOption(options.size + 1, BrowserScrollBarFadeDelay.menuLabel(current())) { cycle() })
    }

    private fun apply(delayMs: Int) {
        webView.scrollBarDefaultDelayBeforeFade = delayMs
    }
}
