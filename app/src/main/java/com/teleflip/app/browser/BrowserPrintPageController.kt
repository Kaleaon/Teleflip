// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.print.PrintManager
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Print page, owned outside [BrowserActivity]
 * behind [BrowserModeControllers] like the other
 * mode entries.
 *
 * One LSK menu entry: Print page hands the page
 * showing to the system print spooler, which is
 * also Android's save-as-PDF route — the spooler
 * screen is keypad-operable and Joe picks a
 * printer or "Save as PDF" there. Nothing here
 * ever printed before: no print adapter was ever
 * created, so a page could be saved as a web
 * archive but never as a PDF. A handset without
 * a print spooler (possible on Android Go) gets
 * a plain announcement instead of a crash, and
 * only http/https pages qualify
 * ([BrowserPrintPage]).
 *
 * Mini-app sessions never get the entry: a mini
 * app's pages are not Joe's to print
 * ([allowPrintPage] false).
 */
class BrowserPrintPageController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowPrintPage: Boolean = true,
) {
    fun printCurrentPage() {
        if (!allowPrintPage) return
        val jobName = BrowserPrintPage.jobName(webView.title, webView.url)
        if (jobName == null) {
            announce("This page cannot be printed")
            return
        }
        val printManager = context.getSystemService(PrintManager::class.java)
        if (printManager == null) {
            announce("Printing is not available on this phone")
            return
        }
        printManager.print(jobName, webView.createPrintDocumentAdapter(jobName), null)
    }

    /** The print-page entry for the LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowPrintPage) return
        options.add(MenuOption(options.size + 1, "🖨 Print page") { printCurrentPage() })
    }
}
