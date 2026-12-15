package com.teleflip.app.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser open-in-other-app (Via-browser parity), owned
 * outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * One LSK menu entry hands the current page to the system
 * chooser as a plain VIEW intent, so a page that breaks in
 * this WebView can be tried in the phone's other browser
 * (or any app that claims the link) without copying the
 * address by hand. TeleFlip itself only claims t.me hosts,
 * so it does not offer itself for ordinary pages. A page
 * that is not a real web page, or a phone with no app for
 * the link, says so in plain language.
 *
 * Mini-app sessions never get the entry: a mini app's
 * address is not a page to hand around, so it is hidden
 * ([allowOpenExternal] false).
 */
class BrowserOpenExternalController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowOpenExternal: Boolean = true,
) {
    fun openCurrentPage() {
        if (!allowOpenExternal) return
        val url = BrowserOpenExternal.openableUrl(webView.url)
        if (url == null) {
            announce("This page cannot be opened in another app")
            return
        }
        val view =
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
        try {
            context.startActivity(Intent.createChooser(view, BrowserOpenExternal.chooserTitle(url)))
        } catch (e: ActivityNotFoundException) {
            announce("No other app can open this page")
        }
    }

    /** The open-in-other-app entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowOpenExternal) return
        options.add(MenuOption(options.size + 1, "🌐 Open in other app") { openCurrentPage() })
    }
}
