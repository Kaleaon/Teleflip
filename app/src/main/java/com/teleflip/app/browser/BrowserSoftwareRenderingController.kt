package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser software rendering, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default off, the platform
 * default TeleFlip has always shipped) is applied
 * to this session's [WebView] at construction —
 * before any page loads — and each menu tap flips
 * it and persists it. No reload: changing the
 * layer type redraws the page being read in place,
 * so the reader keeps their place while checking
 * whether software drawing fixes a page that drew
 * blank or garbled.
 *
 * A mini-app session
 * ([allowSoftwareRenderingToggle] false) always
 * keeps it off and never shows the entry, so a
 * mini app renders exactly as it shipped whatever
 * the stored choice says.
 */
class BrowserSoftwareRenderingController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowSoftwareRenderingToggle: Boolean = true,
) {
    private var suspendedForTrim = false

    init {
        apply(current())
    }

    fun current(): Boolean =
        BrowserSoftwareRendering.effective(
            BrowserStorage.isSoftwareRenderingEnabled(context),
            allowSoftwareRenderingToggle,
        )

    fun toggle() {
        if (!allowSoftwareRenderingToggle) return
        suspendedForTrim = false
        val enabled = !current()
        BrowserStorage.setSoftwareRenderingEnabled(context, enabled)
        apply(enabled)
        announce(BrowserSoftwareRendering.announcement(enabled))
    }

    /** Temporarily release the software-layer backing bitmap under memory pressure without changing stored prefs. */
    fun suspendForMemoryTrim() {
        suspendedForTrim = true
        apply(false)
    }

    /** Restore persisted software-rendering preference on resume if suspended by memory trim. */
    fun restoreAfterMemoryTrim() {
        if (!suspendedForTrim) return
        suspendedForTrim = false
        apply(current())
    }

    /** The software-rendering entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowSoftwareRenderingToggle) return
        options.add(MenuOption(options.size + 1, BrowserSoftwareRendering.menuLabel(current())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.setLayerType(BrowserSoftwareRendering.layerType(enabled), null)
    }
}
