// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure URL parsing, status formatting, and TDLib error mapping for
 * Telegram Premium gift codes. Free of Android imports so all link
 * shapes and edge cases are JVM unit-testable.
 */
object GiftCodePolicy {
    private val TELEGRAM_HOSTS = setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")
    private val CODE_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")

    /** Pure preview summary for a checked Telegram Premium gift code. */
    data class GiftCodeSummary(
        val monthCount: Int = 0,
        val dayCount: Int = 0,
        val isFromGiveaway: Boolean = false,
        val creatorLabel: String = "",
        val useDate: Int = 0,
        val isClaimed: Boolean = useDate > 0,
    )

    /**
     * Parse a Telegram Premium gift code URL and return the slug, or null
     * when the input is not a valid gift code link.
     *
     * Accepts:
     * - `https://t.me/giftcode/<code>`, `http://t.me/giftcode/<code>`, `t.me/giftcode/<code>`
     * - `telegram.me/giftcode/<code>` (with or without scheme / `www.`)
     * - `tg://giftcode?slug=<code>`
     */
    fun parseGiftCodeLink(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty() || url.any { it.isWhitespace() }) return null
        if (url.startsWith("tg://", ignoreCase = true)) {
            return parseTgGiftCodeLink(url)
        }
        val scheme = if (url.contains("://")) url.substringBefore("://").lowercase(Locale.US) else ""
        if (scheme.isNotEmpty() && scheme != "http" && scheme != "https") return null
        val rest = url.substringAfter("://", url)
        val host =
            rest
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfter('@')
                .substringBefore(':')
                .lowercase(Locale.US)
        if (host !in TELEGRAM_HOSTS) return null
        val segments =
            rest
                .substringAfter('/', "")
                .substringBefore('?')
                .substringBefore('#')
                .split('/')
                .filter { it.isNotEmpty() }
        if (segments.size != 2 || !segments[0].equals("giftcode", ignoreCase = true)) return null
        return validCode(segments[1])
    }

    /**
     * True when [raw] targets the Telegram gift code route (`t.me/giftcode...`,
     * `telegram.me/giftcode...`, or `tg://giftcode...`), even if the slug is
     * missing or malformed, so callers can show a clear error instead of
     * falling through to an external intent.
     */
    fun isGiftCodeRoute(raw: String?): Boolean {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty() || url.any { it.isWhitespace() }) return false
        if (url.startsWith("tg://", ignoreCase = true)) {
            val host =
                url
                    .substringAfter("://")
                    .substringBefore('/')
                    .substringBefore('?')
                    .substringBefore('#')
                    .lowercase(Locale.US)
            return host == "giftcode"
        }
        val rest = url.substringAfter("://", url)
        val host =
            rest
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfter('@')
                .substringBefore(':')
                .lowercase(Locale.US)
        if (host !in TELEGRAM_HOSTS) return false
        val firstSegment =
            rest
                .substringAfter('/', "")
                .substringBefore('?')
                .substringBefore('#')
                .split('/')
                .firstOrNull { it.isNotEmpty() }
        return firstSegment.equals("giftcode", ignoreCase = true)
    }

    /** Validate a raw gift code string, returning the trimmed slug or null. */
    fun validCode(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.takeIf { CODE_PATTERN.matches(it) }
    }

    /** Canonical shareable URL for a gift code. */
    fun giftCodeUrl(code: String): String = "https://t.me/giftcode/${code.trim()}"

    /** Human-readable duration label, e.g. "3 months", "14 days", or "Telegram Premium". */
    fun durationLabel(
        monthCount: Int,
        dayCount: Int,
    ): String {
        val parts =
            listOf(
                when {
                    monthCount == 1 -> "1 month"
                    monthCount > 1 -> "$monthCount months"
                    else -> ""
                },
                when {
                    dayCount == 1 -> "1 day"
                    dayCount > 1 -> "$dayCount days"
                    else -> ""
                },
            ).filter { it.isNotBlank() }
        return if (parts.isEmpty()) "Telegram Premium" else parts.joinToString(", ")
    }

    /** D-pad preview menu lines for a checked gift code. */
    fun previewLines(summary: GiftCodeSummary): List<String> {
        val lines = mutableListOf<String>()
        val duration = durationLabel(summary.monthCount, summary.dayCount)
        lines += "💎 Duration: $duration of Telegram Premium"
        lines +=
            if (summary.isFromGiveaway) {
                "🎁 Source: Giveaway prize"
            } else {
                "🎁 Source: Direct gift"
            }
        val creator = summary.creatorLabel.trim()
        if (creator.isNotEmpty()) {
            lines += "👤 From: $creator"
        }
        lines +=
            if (summary.isClaimed) {
                val dateSuffix =
                    if (summary.useDate > 0) {
                        val formatted =
                            SimpleDateFormat("yyyy-MM-dd", Locale.US)
                                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                                .format(Date(summary.useDate * 1000L))
                        " ($formatted)"
                    } else {
                        ""
                    }
                "✅ Status: Already claimed$dateSuffix"
            } else {
                "✨ Status: Unclaimed — ready to redeem"
            }
        return lines
    }

    /** Confirmation prompt body shown before calling ApplyPremiumGiftCode. */
    fun confirmRedeemText(
        monthCount: Int,
        dayCount: Int,
    ): String = "Activate ${durationLabel(monthCount, dayCount)} of Telegram Premium on your account?"

    /** Map TDLib gift code errors to clear plain-text messages. */
    fun formatError(rawError: String?): String {
        val trimmed = rawError?.trim().orEmpty()
        val upper = trimmed.uppercase(Locale.US)
        return when {
            upper.contains("EXPIRED") -> "This gift code has expired."
            upper.contains("ALREADY_USED") || upper.contains("ALREADY_CLAIMED") ->
                "This gift code has already been claimed."
            upper.contains("NOT_FOUND") || upper.contains("INVALID") ->
                "This gift code is invalid or no longer exists."
            upper.contains("PREMIUM_CURRENTLY_UNAVAILABLE") ->
                "Telegram Premium is currently unavailable for this account."
            trimmed.isNotEmpty() -> "Gift code error: $trimmed"
            else -> "Could not process this gift code."
        }
    }

    private fun parseTgGiftCodeLink(url: String): String? {
        val afterScheme = url.substringAfter("://")
        val host =
            afterScheme
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .lowercase(Locale.US)
        if (host != "giftcode") return null
        val query = afterScheme.substringAfter('?', "").substringBefore('#')
        val slug =
            query
                .split('&')
                .firstNotNullOfOrNull { pair ->
                    val key = pair.substringBefore('=')
                    if (key.equals("slug", ignoreCase = true)) pair.substringAfter('=', "") else null
                }
        return validCode(slug)
    }
}
