package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser open-in-other-app (Via-browser parity), owned
 * outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * One Page 1 LSK menu entry hands the current web page to the device's
 * default app handler (or a non-browser native app when `Native apps first`
 * is active) without forcing an extra chooser unless requested, and works in
 * both standard browsing and Mini App sessions for valid `http`/`https` pages.
 */
class BrowserOpenExternalController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowOpenExternal: Boolean = true,
) {
    fun openCurrentPage(forceChooser: Boolean = false) {
        if (!allowOpenExternal) return
        val url = BrowserOpenExternal.openableUrl(webView.url)
        if (url == null) {
            announce("This page cannot be opened in another app")
            return
        }
        val mode = ExternalLinkLauncher.resolveLinkRoutingMode(context)
        if (!ExternalLinkLauncher.openInExternalApp(context, url, mode, forceChooser = forceChooser)) {
            announce("No other app can open this page")
        }
    }

    /** The open-in-other-app entry for Page 1 of the root LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowOpenExternal) return
        if (BrowserOpenExternal.openableUrl(webView.url) == null) return
        options.add(MenuOption(options.size + 1, "🌐 Open in other app") { openCurrentPage() })
    }
}
