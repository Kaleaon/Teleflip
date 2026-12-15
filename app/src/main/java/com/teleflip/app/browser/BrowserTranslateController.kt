package com.teleflip.app.browser

import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser translate page (Via-browser parity), owned outside
 * [BrowserActivity] behind [BrowserModeControllers] like the
 * other mode entries.
 *
 * One LSK menu entry: Translate page reloads the page showing
 * through Google Translate's web-page proxy into English
 * ([BrowserTranslate]). A page that cannot be translated —
 * the blank page, a non-web scheme, an explicit port, or a
 * page already translated — says so in plain language instead
 * of loading nothing silently. Back returns to the original
 * page, since the translation is an ordinary navigation.
 *
 * Mini-app sessions never get the entry: a mini app has its
 * own language handling, so it is hidden ([allowTranslate]
 * false).
 */
class BrowserTranslateController(
    private val webView: WebView,
    private val announce: (String) -> Unit,
    private val allowTranslate: Boolean = true,
) {
    fun translateCurrentPage() {
        if (!allowTranslate) return
        val translated = BrowserTranslate.translatedUrl(webView.url)
        if (translated == null) {
            announce("This page cannot be translated")
        } else {
            announce("Translating page")
            webView.loadUrl(translated)
        }
    }

    /** The translate entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowTranslate) return
        options.add(MenuOption(options.size + 1, "🌐 Translate page") { translateCurrentPage() })
    }
}
