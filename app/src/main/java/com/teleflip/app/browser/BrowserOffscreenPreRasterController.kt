package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser offscreen pre-raster, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default off, the platform
 * default TeleFlip has always shipped) is applied
 * to this session's [WebView] at construction —
 * before any page loads — and each menu tap flips
 * it, persists it, and reloads the page so the
 * new rendering choice takes effect on the page
 * being read.
 *
 * A mini-app session ([allowPreRasterToggle]
 * false) always keeps it off and never shows the
 * entry, so a mini app keeps the exact behaviour
 * and memory footprint it shipped with whatever
 * the stored choice says.
 */
class BrowserOffscreenPreRasterController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowPreRasterToggle: Boolean = true,
) {
    private var suspendedForTrim = false

    init {
        apply(current())
    }

    fun current(): Boolean =
        BrowserOffscreenPreRaster.effective(
            BrowserStorage.isOffscreenPreRasterEnabled(context),
            allowPreRasterToggle,
        )

    fun toggle() {
        if (!allowPreRasterToggle) return
        suspendedForTrim = false
        val enabled = !current()
        BrowserStorage.setOffscreenPreRasterEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserOffscreenPreRaster.announcement(enabled))
    }

    /** Temporarily disable offscreen pre-raster under memory pressure without changing stored prefs. */
    fun suspendForMemoryTrim() {
        suspendedForTrim = true
        apply(false)
    }

    /** Restore persisted offscreen pre-raster preference on resume if suspended by memory trim. */
    fun restoreAfterMemoryTrim() {
        if (!suspendedForTrim) return
        suspendedForTrim = false
        apply(current())
    }

    /** The pre-render entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowPreRasterToggle) return
        options.add(MenuOption(options.size + 1, BrowserOffscreenPreRaster.menuLabel(current())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.setOffscreenPreRaster(enabled)
    }
}
