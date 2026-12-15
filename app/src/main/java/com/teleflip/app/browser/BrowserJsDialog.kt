// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Page script dialogs (alert, confirm, prompt), kept
 * pure so the wording rules are unit-testable without
 * a WebView.
 *
 * No script-dialog handler was installed, so the
 * platform's touch-oriented dialog answered every
 * page: it does not name the site plainly enough to
 * tell a real page question from a page pretending
 * to be the phone, and its prompt field is not the
 * keypad text entry Joe types with everywhere else.
 * Now each dialog names the site first, the message
 * is trimmed and capped so a page cannot bury the
 * question (or the answer buttons) under a wall of
 * text, and a blank message still reads as a
 * question from that site rather than an empty box.
 */
object BrowserJsDialog {
    /** Longest page message shown; the rest is cut. */
    const val MAX_MESSAGE_LENGTH = 500

    /** Longest pre-filled prompt answer kept. */
    const val MAX_DEFAULT_LENGTH = 500

    /**
     * The page's message as shown: trimmed, capped at
     * [MAX_MESSAGE_LENGTH] with an ellipsis when cut,
     * and empty when the page sent nothing usable (the
     * caller then shows its own plain wording).
     */
    fun messageText(message: String?): String {
        val trimmed = message?.trim().orEmpty()
        if (trimmed.length <= MAX_MESSAGE_LENGTH) return trimmed
        return trimmed.take(MAX_MESSAGE_LENGTH).trimEnd() + "…"
    }

    /**
     * The prompt's starting text: the page's default,
     * capped so a huge default cannot wedge the small
     * keypad field, empty when the page sent none.
     */
    fun defaultText(defaultValue: String?): String = defaultValue.orEmpty().take(MAX_DEFAULT_LENGTH)

    /**
     * The site named in the dialog title: the page
     * address without its scheme, cut at the first
     * path separator, so the title reads as the site
     * asking — never as TeleFlip or the phone asking.
     * An unusable address falls back to naming no
     * site at all.
     */
    fun siteLabel(url: String?): String {
        val trimmed = url?.trim().orEmpty()
        val withoutScheme = trimmed.substringAfter("://", trimmed)
        val host = withoutScheme.substringBefore('/').substringBefore('?').trim()
        return host.ifEmpty { "This site" }
    }
}
