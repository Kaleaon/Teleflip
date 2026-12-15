package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser fit-page-width, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default off, the platform
 * default TeleFlip has always shipped) is applied
 * to this session's [WebView] at construction —
 * before any page loads — and each menu tap flips
 * it, persists it, and reloads: the viewport is
 * decided when a page loads, so the page being
 * read is re-laid-out straight away rather than
 * only the next one.
 *
 * A mini-app session ([allowFitPageWidthToggle]
 * false) always keeps it off and never shows the
 * entry, so a mini app lays out exactly as it
 * shipped whatever the stored choice says.
 */
class BrowserFitPageWidthController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowFitPageWidthToggle: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Boolean =
        BrowserFitPageWidth.effective(
            BrowserStorage.isFitPageWidthEnabled(context),
            allowFitPageWidthToggle,
        )

    fun toggle() {
        if (!allowFitPageWidthToggle) return
        val enabled = !current()
        BrowserStorage.setFitPageWidthEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserFitPageWidth.announcement(enabled))
    }

    /** The fit-page-width entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFitPageWidthToggle) return
        options.add(MenuOption(options.size + 1, BrowserFitPageWidth.menuLabel(current())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.useWideViewPort = enabled
        webView.settings.loadWithOverviewMode = enabled
    }
}
