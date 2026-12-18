// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Pure policy for Telegram sticker and custom emoji pack deep links
 * (`t.me/addstickers/<slug>`, `t.me/addemoji/<slug>`,
 * `tg://addstickers?set=<slug>`, `tg://addemoji?set=<slug>`) and
 * preview dialog labels. No Android imports; plain-JUnit testable.
 */
object StickerPackPolicy {
    data class PackLink(
        val slug: String,
        val isCustomEmoji: Boolean,
    )

    private val TELEGRAM_HOSTS = setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")
    private val PACK_ROUTES = setOf("addstickers", "addemoji")
    private val SLUG_REGEX = Regex("[A-Za-z0-9_]{1,64}")

    /**
     * Parse a sticker or custom emoji pack link, returning null for
     * non-pack links or malformed slugs.
     */
    fun parsePackLink(raw: String?): PackLink? {
        val url = raw?.trim().orEmpty()
        val parsed =
            if (url.isEmpty() || url.any { it.isWhitespace() }) {
                null
            } else if (url.startsWith("tg://", ignoreCase = true)) {
                parseTgPackLink(url)
            } else {
                parseHttpPackLink(url)
            }
        return parsed
    }

    /**
     * True when [raw] targets an `addstickers` or `addemoji` route
     * (even if the slug is missing or invalid) so callers can show an
     * in-app error instead of falling through to an external browser.
     */
    fun isPackRoute(raw: String?): Boolean {
        val url = raw?.trim().orEmpty()
        val matched =
            if (url.isEmpty() || url.any { it.isWhitespace() }) {
                false
            } else if (url.startsWith("tg://", ignoreCase = true)) {
                tgHost(url) in PACK_ROUTES
            } else {
                val (host, segments) = httpHostAndSegments(url)
                host in TELEGRAM_HOSTS && segments.firstOrNull()?.lowercase() in PACK_ROUTES
            }
        return matched
    }

    fun packTypeLabel(
        isCustomEmoji: Boolean,
        isMask: Boolean = false,
    ): String =
        when {
            isCustomEmoji -> "Custom Emoji"
            isMask -> "Mask Pack"
            else -> "Sticker Pack"
        }

    fun headerMeta(
        isCustomEmoji: Boolean,
        isMask: Boolean,
        count: Int,
    ): String {
        val typeLabel = packTypeLabel(isCustomEmoji, isMask)
        val unit =
            when {
                isCustomEmoji && count == 1 -> "emoji"
                isCustomEmoji -> "emojis"
                count == 1 -> "sticker"
                else -> "stickers"
            }
        return "$typeLabel • $count $unit"
    }

    fun installStatusLabel(isInstalled: Boolean): String = if (isInstalled) "Installed" else "Not installed"

    fun formatError(rawError: String?): String {
        val detail = rawError?.trim().orEmpty()
        return when {
            detail.contains("STICKERSET_INVALID", ignoreCase = true) ||
                detail.contains("not found", ignoreCase = true) ->
                "Sticker pack not found or was deleted"
            detail.isEmpty() -> "Could not load sticker pack"
            else -> "Could not load sticker pack: $detail"
        }
    }

    private fun parseTgPackLink(url: String): PackLink? {
        val host = tgHost(url)
        val query = url.substringAfter('?', "").substringBefore('#')
        val slug = queryParam(query, "set")?.takeIf { SLUG_REGEX.matches(it) }
        return if (host in PACK_ROUTES && slug != null) {
            PackLink(slug = slug, isCustomEmoji = host == "addemoji")
        } else {
            null
        }
    }

    private fun parseHttpPackLink(url: String): PackLink? {
        val (host, segments) = httpHostAndSegments(url)
        val route = segments.firstOrNull()?.lowercase()
        val slug = segments.getOrNull(1)?.takeIf { SLUG_REGEX.matches(it) }
        val isTwoSegmentTelegramHost = host in TELEGRAM_HOSTS && segments.size == 2
        return if (isTwoSegmentTelegramHost && route in PACK_ROUTES && slug != null) {
            PackLink(slug = slug, isCustomEmoji = route == "addemoji")
        } else {
            null
        }
    }
}

private fun tgHost(url: String): String =
    url
        .substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .lowercase()

private fun httpHostAndSegments(url: String): Pair<String, List<String>> {
    val rest = url.substringAfter("://", url)
    val host =
        rest
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfter('@')
            .substringBefore(':')
            .lowercase()
    val segments =
        rest
            .substringAfter('/', "")
            .substringBefore('?')
            .substringBefore('#')
            .split('/')
            .filter { it.isNotEmpty() }
    return host to segments
}

private fun queryParam(
    query: String,
    key: String,
): String? =
    query
        .split('&')
        .firstOrNull { it.substringBefore('=').equals(key, ignoreCase = true) && '=' in it }
        ?.substringAfter('=')
        ?.ifEmpty { null }
