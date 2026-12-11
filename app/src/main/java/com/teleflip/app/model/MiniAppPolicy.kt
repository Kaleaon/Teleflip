// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Mini Apps / Web Apps (parity queue B11 slice 1, Dec 10 2026).
 * Bot inline and reply-keyboard web-app buttons used to fall
 * through to "not yet supported". TDLib resolves them to a signed
 * https URL (OpenWebApp for inline buttons, GetWebAppUrl for
 * keyboard buttons) which the existing D-pad WebView browser
 * hosts. This policy holds the pure decisions: which resolved
 * URLs may open, how the button and confirm prompt are worded,
 * and the failure wording. The resolved URL carries signed
 * init data, so prompts show only the host, never the full URL,
 * and the browser session must not write it to history.
 * Pure: no Android classes, plain-JUnit testable.
 */
object MiniAppPolicy {
    /** Where the web-app button came from; picks the TDLib call. */
    enum class Source { INLINE, KEYBOARD }

    /**
     * The URL to load, or null when it must not open: Mini Apps
     * are https-only, and a blank, spaced, or non-https value
     * from TDLib is a failure, not something to guess at.
     */
    fun openableUrl(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty() || url.any { it.isWhitespace() }) return null
        if (!url.startsWith("https://", ignoreCase = true)) return null
        return if (hostOf(url) == null) null else url
    }

    /** Host part of an https URL, lowercased, or null if absent. */
    fun hostOf(url: String): String? {
        val rest = url.trim().substringAfter("://", "")
        val host =
            rest.substringBefore('/').substringBefore('?').substringBefore('#')
                .substringAfter('@').substringBefore(':').lowercase()
        return host.takeIf { it.contains('.') && it.none { c -> c.isWhitespace() } }
    }

    /** Bot-buttons menu row: the bot's label, marked as a Mini App. */
    fun buttonLabel(label: String): String {
        val text = label.trim().ifEmpty { "Mini App" }
        return "🌐 $text (Mini App)"
    }

    /** Confirm prompt body: label + host only, never the signed URL. */
    fun confirmText(
        label: String,
        url: String,
    ): String {
        val host = hostOf(url) ?: "an unknown site"
        val text = label.trim().ifEmpty { "Mini App" }
        return "$text opens a Mini App at $host in the TeleFlip browser. " +
            "The bot receives your Telegram sign-in data for this app."
    }

    /** Toast when TDLib cannot resolve the button to a URL. */
    fun failureLabel(detail: String?): String {
        val text = detail?.trim().orEmpty()
        return if (text.isEmpty()) "Could not open this Mini App" else "Could not open this Mini App: $text"
    }
}
