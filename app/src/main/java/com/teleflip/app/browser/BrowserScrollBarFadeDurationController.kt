package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser scroll-bar fade duration, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default
 * [BrowserScrollBarFadeDuration.DEFAULT_DURATION_MS],
 * the platform default TeleFlip has always
 * shipped) is applied to this session's [WebView]
 * at construction — before any page loads — and
 * each menu tap cycles it and persists it. No
 * reload: the fade duration is a view property,
 * so the change shows on the page being read
 * straight away.
 *
 * A mini-app session ([allowDurationChoice]
 * false) always keeps the default duration and
 * never shows the entry, so a mini app keeps the
 * exact appearance it shipped with whatever the
 * stored choice says.
 */
class BrowserScrollBarFadeDurationController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowDurationChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserScrollBarFadeDuration.effective(
            BrowserStorage.scrollBarFadeDurationMs(context),
            allowDurationChoice,
        )

    fun cycle() {
        if (!allowDurationChoice) return
        val durationMs = BrowserScrollBarFadeDuration.next(current())
        BrowserStorage.setScrollBarFadeDurationMs(context, durationMs)
        apply(durationMs)
        announce(BrowserScrollBarFadeDuration.announcement(durationMs))
    }

    /** The fade-duration entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowDurationChoice) return
        options.add(MenuOption(options.size + 1, BrowserScrollBarFadeDuration.menuLabel(current())) { cycle() })
    }

    private fun apply(durationMs: Int) {
        webView.scrollBarFadeDuration = durationMs
    }
}
