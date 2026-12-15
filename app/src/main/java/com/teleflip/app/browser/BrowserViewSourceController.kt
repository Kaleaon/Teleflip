package com.teleflip.app.browser

import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser view page source (Via-browser parity), owned
 * outside [BrowserActivity] so the Activity stays under the
 * LargeClass threshold — the same split as
 * [BrowserTranslateController].
 *
 * The LSK menu entry loads the current page under the
 * view-source: scheme, so its HTML renders as text the
 * D-pad can walk; Back returns to the page. A page that
 * does not qualify (already source, about:/data:/file:,
 * no host) is refused in plain language and nothing loads.
 * View-source pages are never written to history — see
 * [BrowserModeControllers.shouldRecordHistory].
 *
 * Mini-app sessions never get the entry: a mini app's
 * markup is not Joe's to inspect ([allowViewSource] false).
 */
class BrowserViewSourceController(
    private val webView: WebView,
    private val announce: (String) -> Unit,
    private val allowViewSource: Boolean = true,
) {
    fun viewSource() {
        if (!allowViewSource) return
        val sourceUrl = BrowserViewSource.viewSourceUrlFor(webView.url)
        if (sourceUrl == null) {
            announce("No page source to show here")
            return
        }
        webView.loadUrl(sourceUrl)
        announce("Viewing page source")
    }

    /** The view-source entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowViewSource) return
        options.add(
            MenuOption(options.size + 1, "🧾 View page source") {
                viewSource()
            },
        )
    }
}
