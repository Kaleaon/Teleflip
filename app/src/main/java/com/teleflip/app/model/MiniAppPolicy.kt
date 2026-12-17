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
 * Slice 2 adds the two entry points that are not buttons: a
 * bot's main Mini App (GetMainWebApp, from the bot chat menu)
 * and t.me/<bot>/<app> links (GetWebAppLinkUrl). Parsing those
 * links is pure and lives here too.
 * Pure: no Android classes, plain-JUnit testable.
 */
object MiniAppPolicy {
    /** Where the web-app button came from; picks the TDLib call. */
    enum class Source { INLINE, KEYBOARD }

    /** Origin of a resolved Mini App session passed into BrowserActivity. */
    enum class LaunchSource {
        INLINE,
        KEYBOARD,
        MAIN,
        LINK,
        ;

        companion object {
            fun fromNameOrDefault(name: String?): LaunchSource = entries.firstOrNull { it.name == name } ?: INLINE
        }
    }

    /** Structured Mini App launch metadata preserved across the :browser process boundary. */
    data class LaunchSession(
        val url: String,
        val chatId: Long = 0L,
        val botUserId: Long = 0L,
        val launchId: Long = 0L,
        val buttonText: String = "",
        val source: LaunchSource = LaunchSource.INLINE,
    )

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
            rest
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfter('@')
                .substringBefore(':')
                .lowercase()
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

    /** A t.me/<bot>/<app> Mini App link, parsed. */
    data class AppLink(
        val botUsername: String,
        val shortName: String,
        val startParameter: String,
    )

    // First path segments that are Telegram routes, never a bot
    // username, so t.me/proxy/... etc. stay on their own paths.
    private val RESERVED =
        setOf("proxy", "socks", "joinchat", "share", "addstickers", "addemoji", "c", "s", "iv", "bg", "setlanguage", "giftcode")

    private val NAME = Regex("[A-Za-z0-9_]{1,64}")
    private val START = Regex("[A-Za-z0-9_-]{1,512}")

    /**
     * Parse a Mini App link: t.me/<bot>/<app> (https, http, or
     * schemeless, optional ?startapp=) and the tg:// form
     * tg://resolve?domain=<bot>&appname=<app>[&startapp=].
     * Null for anything else — in particular t.me/<chat>/<id>
     * message links (numeric second segment) and reserved
     * routes, which keep their existing handling.
     */
    fun parseAppLink(raw: String?): AppLink? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty() || url.any { it.isWhitespace() }) return null
        val query = url.substringAfter('?', "")
        val start = queryParam(query, "startapp")?.takeIf { START.matches(it) }.orEmpty()
        if (url.startsWith("tg://", ignoreCase = true)) {
            val host =
                url
                    .substringAfter("://")
                    .substringBefore('/')
                    .substringBefore('?')
                    .lowercase()
            if (host != "resolve") return null
            val bot = queryParam(query, "domain").orEmpty()
            val app = queryParam(query, "appname").orEmpty()
            return appLink(bot, app, start)
        }
        val rest = url.substringAfter("://", url)
        val host =
            rest
                .substringBefore('/')
                .substringBefore('?')
                .substringAfter('@')
                .substringBefore(':')
                .lowercase()
        if (host !in setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")) return null
        val segments =
            rest
                .substringAfter('/', "")
                .substringBefore('?')
                .substringBefore('#')
                .split('/')
                .filter { it.isNotEmpty() }
        if (segments.size != 2) return null
        return appLink(segments[0], segments[1], start)
    }

    private fun appLink(
        bot: String,
        app: String,
        start: String,
    ): AppLink? {
        if (!NAME.matches(bot) || !NAME.matches(app)) return null
        if (bot.lowercase() in RESERVED) return null
        if (app.all { it.isDigit() }) return null
        return AppLink(bot, app, start)
    }

    private fun queryParam(
        query: String,
        name: String,
    ): String? =
        query
            .split('&')
            .firstNotNullOfOrNull { pair ->
                val key = pair.substringBefore('=')
                if (key.equals(name, ignoreCase = true)) pair.substringAfter('=', "") else null
            }?.takeIf { it.isNotEmpty() }

    /** Confirm prompt for a link/main entry, before TDLib resolves it. */
    fun entryConfirmText(name: String): String {
        val text = name.trim().ifEmpty { "Mini App" }
        return "$text opens a Mini App in the TeleFlip browser. " +
            "The bot receives your Telegram sign-in data for this app."
    }
}
