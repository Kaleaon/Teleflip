// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Pure-JVM extractor for clickable URLs inside user, group, and channel bios.
 *
 * Detects explicit `http://`, `https://`, `tg://` links, schemeless Telegram
 * links (`t.me/...`, `telegram.me/...`), and `www.` web links while ignoring
 * blocked or unsupported schemes (`file:`, `javascript:`, `data:`, `intent:`).
 */
object BioLinkExtractor {
    private val URL_CANDIDATE_REGEX =
        Regex(
            pattern =
                "(?i)(?:https?://[^\\s<>\"']+" +
                    "|tg://[^\\s<>\"']+" +
                    "|(?<![a-z0-9._-])(?:www\\.)?(?:t\\.me|telegram\\.me)/[^\\s<>\"']+" +
                    "|(?<![a-z0-9._-])www\\.[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:/[^\\s<>\"']*)?)",
        )

    private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?', '\'', '"')

    /** Returns distinct routable URLs found in [bio], in order of appearance. */
    fun extract(bio: String?): List<String> {
        if (bio.isNullOrBlank()) return emptyList()
        return URL_CANDIDATE_REGEX
            .findAll(bio)
            .mapNotNull { match -> sanitizeCandidate(match.value) }
            .distinct()
            .toList()
    }

    private fun sanitizeCandidate(raw: String): String? {
        var cleaned = trimTrailingPunctuation(raw.trim())
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase()
        val routable =
            when {
                lower.startsWith("http://") || lower.startsWith("https://") -> {
                    BrowserOpenExternal.openableUrl(cleaned)
                }
                lower.startsWith("tg://") -> cleaned
                lower.startsWith("t.me/") ||
                    lower.startsWith("telegram.me/") ||
                    lower.startsWith("www.t.me/") ||
                    lower.startsWith("www.telegram.me/") -> cleaned
                lower.startsWith("www.") -> BrowserOpenExternal.openableUrl("https://$cleaned")
                else -> null
            } ?: return null
        if (LinkRouter.route(routable, webViewAvailable = true) == LinkDestination.Unsupported) {
            return null
        }
        return routable
    }

    private fun trimTrailingPunctuation(input: String): String {
        var result = input
        while (result.isNotEmpty()) {
            val last = result.last()
            val shouldTrim =
                when {
                    last in TRAILING_PUNCTUATION -> true
                    last == ')' -> result.count { it == ')' } > result.count { it == '(' }
                    last == ']' -> result.count { it == ']' } > result.count { it == '[' }
                    last == '}' -> result.count { it == '}' } > result.count { it == '{' }
                    else -> false
                }
            if (!shouldTrim) break
            result = result.dropLast(1)
        }
        return result
    }
}
