package com.teleflip.app.browser

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser share page + copy link (Via-browser parity), owned
 * outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * Two LSK menu entries: Share page hands the current page
 * (title + link, [BrowserSharePage]) to the system share
 * sheet, so it can go to a Telegram chat or any other app;
 * Copy link puts just the link on the clipboard. A page
 * that is not a real web page says so in plain language
 * instead of sharing a dead internal address.
 *
 * Mini-app sessions never get the entries: a mini app's
 * address is not a page to pass around, so they are hidden
 * ([allowShare] false).
 */
class BrowserSharePageController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowShare: Boolean = true,
) {
    fun shareCurrentPage() {
        if (!allowShare) return
        val url = BrowserSharePage.shareableUrl(webView.url)
        if (url == null) {
            announce("This page cannot be shared")
            return
        }
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, BrowserSharePage.shareSubject(webView.title, url))
                putExtra(Intent.EXTRA_TEXT, BrowserSharePage.shareText(webView.title, url))
            }
        try {
            context.startActivity(Intent.createChooser(send, "Share page"))
        } catch (e: ActivityNotFoundException) {
            announce("No app can take this link")
        }
    }

    fun copyCurrentLink() {
        if (!allowShare) return
        val url = BrowserSharePage.shareableUrl(webView.url)
        if (url == null) {
            announce("This page has no link to copy")
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            announce("Copy is not available")
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("Web page link", url))
        announce("Link copied")
    }

    /** The share and copy entries for the LSK menu. */
    fun addMenuEntries(options: MutableList<MenuOption>) {
        if (!allowShare) return
        options.add(MenuOption(options.size + 1, "📤 Share page") { shareCurrentPage() })
        options.add(MenuOption(options.size + 1, "📋 Copy link") { copyCurrentLink() })
    }
}
