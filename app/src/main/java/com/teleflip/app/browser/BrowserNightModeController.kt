package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser night mode (Via-browser parity), owned outside
 * [BrowserActivity] so the Activity stays under the
 * LargeClass threshold — the same split as
 * [BrowserImagesModeController].
 *
 * The toggle persists, applies to the current page at
 * once, and [onPageFinished] re-applies it to every new
 * page. It works by injecting a style element, so it
 * needs JavaScript: while light mode has JS off, turning
 * night mode on is refused in plain language instead of
 * silently doing nothing. Turning it off always works.
 *
 * Mini-app sessions never get the entry and never get the
 * filter ([allowNightMode] false): a mini app's own colors
 * are part of the app.
 */
class BrowserNightModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowNightMode: Boolean = true,
) {
    fun isNightModeEnabled(): Boolean = allowNightMode && BrowserStorage.isNightModeEnabled(context)

    fun toggle() {
        if (!allowNightMode) return
        val enabling = !BrowserStorage.isNightModeEnabled(context)
        if (enabling && !webView.settings.javaScriptEnabled) {
            announce("Night mode needs JavaScript — light mode is on")
            return
        }
        BrowserStorage.setNightModeEnabled(context, enabling)
        applyToCurrentPage()
        announce(if (enabling) "Night mode: on" else "Night mode: off")
    }

    /** Re-apply the persisted state to a page that just finished loading. */
    fun onPageFinished(url: String?) {
        if (!allowNightMode || !BrowserStorage.isNightModeEnabled(context)) return
        if (!webView.settings.javaScriptEnabled) return
        if (!BrowserNightMode.appliesTo(url)) return
        webView.evaluateJavascript(BrowserNightMode.scriptFor(enabled = true), null)
    }

    /** The night-mode entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowNightMode) return
        options.add(
            MenuOption(options.size + 1, if (isNightModeEnabled()) "🌙 Night mode: on" else "🌙 Night mode: off") {
                toggle()
            },
        )
    }

    private fun applyToCurrentPage() {
        if (!webView.settings.javaScriptEnabled) return
        if (!BrowserNightMode.appliesTo(webView.url)) return
        webView.evaluateJavascript(
            BrowserNightMode.scriptFor(BrowserStorage.isNightModeEnabled(context)),
            null,
        )
    }
}
