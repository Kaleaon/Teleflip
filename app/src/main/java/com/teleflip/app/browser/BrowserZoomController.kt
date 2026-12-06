package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser text zoom (phase107 zoom keys), owned outside
 * [BrowserActivity] so the Activity stays under the LargeClass
 * threshold — the same split as [BrowserLinkStepper] for link
 * stepping.
 *
 * Keys `1`/`3` and the LSK menu call [zoomIn]/[zoomOut]/[resetZoom];
 * [restoreZoom] applies the persisted value once per WebView.
 */
class BrowserZoomController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
) {
    fun restoreZoom() {
        webView.settings.textZoom = BrowserStorage.getTextZoom(context)
    }

    fun zoomIn() = applyZoom(BrowserZoomHelper.stepIn(webView.settings.textZoom))

    fun zoomOut() = applyZoom(BrowserZoomHelper.stepOut(webView.settings.textZoom))

    fun resetZoom() = applyZoom(BrowserZoomHelper.DEFAULT_ZOOM)

    /** The zoom trio for the LSK menu, in spec order: in, out, reset. */
    fun addMenuEntries(options: MutableList<MenuOption>) {
        options.add(
            MenuOption(options.size + 1, "🔍 Zoom in") {
                zoomIn()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🔎 Zoom out") {
                zoomOut()
            },
        )
        options.add(
            MenuOption(options.size + 1, "↺ Reset zoom (${webView.settings.textZoom}%)") {
                resetZoom()
            },
        )
    }

    /**
     * Apply a zoom step: set it, persist it, announce it. Stay-put
     * at the ends still announces the level.
     */
    private fun applyZoom(zoom: Int) {
        val sanitized = BrowserZoomHelper.sanitize(zoom)
        webView.settings.textZoom = sanitized
        BrowserStorage.setTextZoom(context, sanitized)
        announce(context.getString(R.string.browser_zoom_level, sanitized))
    }
}
