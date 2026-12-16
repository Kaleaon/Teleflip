// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.WebHistoryItem
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * The LSK menu's Back, Forward, and Reload
 * rows, owned outside [BrowserActivity]
 * behind [BrowserModeControllers] like the
 * other page-state handlers.
 *
 * Back and Forward exist only while they
 * can act and name their destination (see
 * [BrowserNavMenu]); Reload is always
 * offered, and what reloading means — the
 * failed address on the error page, the
 * page itself otherwise — stays the
 * Activity's call, handed in as [onReload]
 * when the menu is built. Mini-app and
 * private-mode sessions get the same rows
 * they always had, minus the dead ones;
 * nothing here is stored or logged.
 */
class BrowserNavMenuController(
    private val webView: WebView,
) {
    /** The navigation rows, in menu order. */
    fun addMenuEntries(
        options: MutableList<MenuOption>,
        onReload: () -> Unit,
    ) {
        val history = webView.copyBackForwardList()
        val current = history.currentIndex
        for (entry in BrowserNavMenu.entries(webView.canGoBack(), webView.canGoForward())) {
            val destinationIndex =
                when (entry) {
                    BrowserNavMenu.Entry.BACK -> current - 1
                    BrowserNavMenu.Entry.FORWARD -> current + 1
                    BrowserNavMenu.Entry.RELOAD -> -1
                }
            val destination =
                if (destinationIndex in 0 until history.size) history.getItemAtIndex(destinationIndex) else null
            options.add(
                MenuOption(options.size + 1, labelFor(entry, destination)) {
                    when (entry) {
                        BrowserNavMenu.Entry.BACK -> if (webView.canGoBack()) webView.goBack()
                        BrowserNavMenu.Entry.FORWARD -> if (webView.canGoForward()) webView.goForward()
                        BrowserNavMenu.Entry.RELOAD -> onReload()
                    }
                },
            )
        }
    }

    private fun labelFor(
        entry: BrowserNavMenu.Entry,
        destination: WebHistoryItem?,
    ): String = BrowserNavMenu.label(entry, destination?.title, destination?.url)
}
