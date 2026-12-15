package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser homepage (Via-browser parity), owned outside
 * [BrowserActivity] behind [BrowserModeControllers] like the
 * other mode toggles.
 *
 * Two LSK menu entries: Home loads the stored homepage, and
 * Set home page stores the page currently showing. With no
 * homepage stored yet, Home says so in plain language instead
 * of loading nothing silently. The choice persists in
 * [BrowserStorage]; only http/https pages qualify
 * ([BrowserHomepage]).
 *
 * Mini-app sessions never get the entries: a mini app has its
 * own start page, so both are hidden ([allowHomepage] false).
 */
class BrowserHomepageController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowHomepage: Boolean = true,
) {
    fun goHome() {
        if (!allowHomepage) return
        val homepage = BrowserStorage.getHomepage(context)
        if (homepage == null) {
            announce("No home page set yet")
        } else {
            webView.loadUrl(homepage)
        }
    }

    fun setHomepageToCurrentPage() {
        if (!allowHomepage) return
        val current = BrowserHomepage.sanitize(webView.url)
        if (current == null) {
            announce("This page cannot be the home page")
        } else {
            BrowserStorage.setHomepage(context, current)
            announce("Home page set")
        }
    }

    /** The homepage entries for the LSK menu, in use order. */
    fun addMenuEntries(options: MutableList<MenuOption>) {
        if (!allowHomepage) return
        options.add(MenuOption(options.size + 1, "🏠 Home") { goHome() })
        options.add(MenuOption(options.size + 1, "🏠 Set home page") { setHomepageToCurrentPage() })
    }
}
