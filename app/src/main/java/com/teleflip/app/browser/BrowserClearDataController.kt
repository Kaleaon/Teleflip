package com.teleflip.app.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog

/**
 * Browser clear browsing data (Via-browser parity), owned
 * outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * One LSK menu entry opens a confirm dialog whose text is
 * [BrowserClearData.confirmText] — Cancel first, so the safe
 * choice holds focus. Confirming clears history, cookies,
 * the page cache, site storage, and saved form entries;
 * bookmarks and browser settings stay. This is also the
 * manual counterpart to private mode, which keeps pages out
 * of history and cache but leaves cookies and site storage
 * shared.
 *
 * Mini-app sessions never get the entry: clearing cookies
 * would sign the mini app out mid-session, so it is hidden
 * ([allowClearData] false).
 */
class BrowserClearDataController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowClearData: Boolean = true,
) {
    fun confirmClear() {
        if (!allowClearData) return
        val options =
            listOf(
                MenuOption(1, "Cancel") {},
                MenuOption(2, "Clear browsing data") { clear() },
            )
        OptionsMenuDialog(context, BrowserClearData.confirmText(), options).show()
    }

    /** The clear-data entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowClearData) return
        options.add(MenuOption(options.size + 1, "🧹 Clear browsing data") { confirmClear() })
    }

    private fun clear() {
        BrowserStorage.clearHistory(context)
        webView.clearCache(true)
        webView.clearFormData()
        val cookies = CookieManager.getInstance()
        cookies.removeAllCookies(null)
        cookies.flush()
        WebStorage.getInstance().deleteAllData()
        announce("Browsing data cleared")
    }
}
