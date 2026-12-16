// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Browser page-title rules, kept pure so
 * they are unit-testable without a WebView.
 *
 * The title bar and the stored title were
 * only ever written when a page reported
 * its title, and only the stored half was
 * cleared — by the address-bar load path
 * alone. Following a link, going Back or
 * Forward, or a redirect cleared neither,
 * so the previous page's title sat over
 * the new page until (unless) it reported
 * one of its own, and a title-less page
 * was written to history and bookmarks
 * under its predecessor's name. Now a
 * page start for any other address drops
 * the old title at once and names the new
 * site in the title bar while it loads; a
 * reload of the same address keeps its
 * title, so the bar does not flicker for
 * nothing. Titles are flattened and capped
 * before they are shown or stored, so a
 * page cannot push the chrome around with
 * newlines or a runaway title, and a page
 * with no usable title is named by its
 * site in the bar while its stored title
 * stays empty, exactly as history and
 * bookmark rows already fall back to the
 * address. Nothing new is stored or
 * logged; private-mode and mini-app
 * sessions follow the same display rule,
 * and the history gate is unchanged.
 */
object BrowserPageTitle {
    /**
     * A reported title as it may be shown
     * and stored: control characters and
     * whitespace runs flattened to single
     * spaces, trimmed, and capped. Null
     * and blank titles are empty.
     */
    fun sanitize(title: String?): String =
        title
            ?.map { if (it.isISOControl()) ' ' else it }
            ?.joinToString("")
            ?.replace(WHITESPACE, " ")
            ?.trim()
            ?.take(MAX_TITLE_LENGTH)
            ?.trimEnd()
            .orEmpty()

    /**
     * Whether the title held for
     * [titleUrl] may stay when a page
     * starts loading [startedUrl]: only
     * a reload of the very same address
     * keeps it. Any other start — a link,
     * Back or Forward, a redirect, or an
     * address that cannot be read — drops
     * it, so one page is never named by
     * another.
     */
    fun keepOnPageStart(
        titleUrl: String?,
        startedUrl: String?,
    ): Boolean {
        val held = titleUrl?.trim().orEmpty()
        val started = startedUrl?.trim().orEmpty()
        return held.isNotEmpty() && held == started
    }

    /**
     * What the title bar shows for a page:
     * its sanitized title, or — while it
     * loads, or if it never reports one —
     * its site, under the same http/https
     * dotted-host bar other browser labels
     * set. A page with neither shows
     * nothing rather than a guess.
     */
    fun displayText(
        title: String?,
        url: String?,
    ): String = sanitize(title).ifEmpty { BrowserRedirectLoop.hostLabel(url).orEmpty() }

    private val WHITESPACE = Regex("\\s+")
    private const val MAX_TITLE_LENGTH = 120
}
