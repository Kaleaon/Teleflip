package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser text encoding (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default UTF-8, the platform
 * default TeleFlip has always shipped) is applied to
 * this session's [WebView] at construction — before any
 * page loads — and each menu tap cycles to the next
 * encoding, persists it, and reloads the page so a page
 * that declared no encoding of its own is re-decoded
 * under the new choice.
 *
 * A mini-app session ([allowEncodingChoice] false)
 * always keeps UTF-8 and never shows the entry, so a
 * mini app keeps the exact behaviour it shipped with
 * whatever the stored choice says.
 */
class BrowserTextEncodingController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowEncodingChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): BrowserTextEncoding =
        BrowserTextEncoding.effective(
            BrowserStorage.getTextEncoding(context),
            allowEncodingChoice,
        )

    fun cycle() {
        if (!allowEncodingChoice) return
        val choice = current().next()
        BrowserStorage.setTextEncoding(context, choice)
        apply(choice)
        webView.reload()
        announce(BrowserTextEncoding.announcement(choice))
    }

    /** The text encoding entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowEncodingChoice) return
        options.add(MenuOption(options.size + 1, BrowserTextEncoding.menuLabel(current())) { cycle() })
    }

    private fun apply(choice: BrowserTextEncoding) {
        webView.settings.defaultTextEncodingName = choice.id
    }
}
