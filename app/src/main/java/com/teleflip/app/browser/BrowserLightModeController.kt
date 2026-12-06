package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser light mode (phase107 JS-off light mode), owned outside
 * [BrowserActivity] so the Activity stays under the LargeClass
 * threshold — the same split as [BrowserZoomController] for zoom.
 *
 * Light mode = browsing with JavaScript OFF: no scripts to
 * download, parse, or run on a Go-class phone. Key `7` and the LSK
 * menu call [toggle]; [restoreJs] applies the persisted value once
 * per WebView.
 *
 * The `onJsDisabling` callback fires when JavaScript is about to
 * be turned off: reader mode and link-jump mode both need the JS
 * indexer, so they must be left first — otherwise the user would
 * be stranded in a mode whose keys silently do nothing.
 */
class BrowserLightModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val onJsDisabling: () -> Unit = {},
) {
    init {
        // The persisted value applies once per WebView, at
        // construction in setupWebView() — replacing the old
        // hardcoded javaScriptEnabled = true.
        restoreJs()
    }

    fun restoreJs() {
        webView.settings.javaScriptEnabled = BrowserStorage.isJavaScriptEnabled(context)
    }

    fun isLightMode(): Boolean = !BrowserStorage.isJavaScriptEnabled(context)

    /**
     * Whether link-jump mode may be ENTERED from [mode]: it needs
     * the JS indexer, so entering is refused while light mode is
     * on — and the refusal is announced here. Leaving link-jump
     * mode is always allowed, or the toggle would strand the user
     * in it. (Spec §2 fallback: the guards live here, not in the
     * Activity — the Activity tripped detekt LargeClass at 608/600
     * with them inline.)
     */
    fun linkModeAllowed(mode: BrowserMode): Boolean {
        if (mode == BrowserMode.SCROLL && isLightMode()) {
            announce(context.getString(R.string.browser_needs_javascript))
            return false
        }
        return true
    }

    /**
     * Whether reader mode may be ENTERED: it needs JS, so entering
     * is refused while light mode is on — and the refusal is
     * announced here. Leaving reader mode is always allowed.
     */
    fun readerModeAllowed(readerModeOn: Boolean): Boolean {
        if (!readerModeOn && isLightMode()) {
            announce(context.getString(R.string.browser_needs_javascript))
            return false
        }
        return true
    }

    fun toggle() {
        if (isLightMode()) {
            apply(enabled = true)
        } else {
            onJsDisabling()
            apply(enabled = false)
        }
    }

    /** The light-mode entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        options.add(
            MenuOption(options.size + 1, if (isLightMode()) "💡 Light mode: on" else "💡 Light mode: off") {
                toggle()
            },
        )
    }

    /**
     * Apply a JS flip: set it, persist it, reload, announce. The
     * setting only takes effect on the next load, so the reload is
     * part of the toggle — it resets scroll to the top of the page.
     */
    private fun apply(enabled: Boolean) {
        webView.settings.javaScriptEnabled = enabled
        BrowserStorage.setJavaScriptEnabled(context, enabled)
        webView.reload()
        announce(
            context.getString(
                if (enabled) R.string.browser_light_mode_off else R.string.browser_light_mode_on,
            ),
        )
    }
}
