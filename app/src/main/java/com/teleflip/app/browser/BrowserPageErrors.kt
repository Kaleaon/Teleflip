// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Page-error wording rules, kept pure so they
 * are unit-testable without a WebView.
 *
 * No onConsoleMessage handler was installed, so
 * a page's JavaScript errors were invisible: a
 * broken page just looked blank or stuck, with
 * no diagnosable reason reachable from the
 * keypad. Now the last few errors of the page
 * showing are kept in memory only — never
 * stored, never sent anywhere — and offered in
 * the LSK menu while they exist.
 *
 * Errors only, deliberately: warnings and log
 * lines are routine on healthy pages and would
 * bury the one line that explains a blank page,
 * as well as fill the short list before it.
 */
object BrowserPageErrors {
    /** Console levels, mirroring the platform's. */
    enum class Level { TIP, LOG, WARNING, ERROR, DEBUG }

    /**
     * The display line for one console message,
     * or null when it is not kept: anything but
     * an error, and an error with no readable
     * text. The text is flattened to one line
     * (controls and whitespace runs become single
     * spaces) and capped, so a hostile or looping
     * page cannot push the menu off a small
     * screen. A clean http/https source names its
     * host, like the other page-failure labels;
     * any other source is omitted rather than
     * shown raw, and a positive line number is
     * kept because it is the diagnosable part.
     */
    fun entry(
        level: Level,
        message: String?,
        sourceId: String?,
        lineNumber: Int,
    ): String? {
        if (level != Level.ERROR) return null
        val text = sanitize(message) ?: return null
        val host = BrowserRedirectLoop.hostLabel(sourceId)
        val line = if (lineNumber > 0) " (line $lineNumber)" else ""
        return if (host == null) "$text$line" else "$host: $text$line"
    }

    /**
     * [existing] with [entry] added: a repeat of
     * the last line is dropped (a looping error
     * is one fact, not five), and only the last
     * [MAX_ENTRIES] lines survive, oldest first
     * out, so the list always describes the page
     * showing now rather than its whole history.
     */
    fun append(
        existing: List<String>,
        entry: String,
    ): List<String> {
        if (existing.lastOrNull() == entry) return existing
        return (existing + entry).takeLast(MAX_ENTRIES)
    }

    private fun sanitize(message: String?): String? {
        val flattened =
            message.orEmpty()
                .map { if (it.isISOControl() || it.isWhitespace()) ' ' else it }
                .joinToString("")
                .replace(WHITESPACE_RUN, " ")
                .trim()
        if (flattened.isEmpty()) return null
        if (flattened.length <= MAX_TEXT_LENGTH) return flattened
        return flattened.take(MAX_TEXT_LENGTH - 1).trimEnd() + "…"
    }

    private val WHITESPACE_RUN = Regex(" +")
    private const val MAX_ENTRIES = 5
    private const val MAX_TEXT_LENGTH = 160
}
