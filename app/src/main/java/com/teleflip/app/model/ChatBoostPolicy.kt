// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val BOOST_TELEGRAM_HOSTS = setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")
private val BOOST_USERNAME_PATTERN = Regex("[A-Za-z0-9_]{1,64}")
private val BOOST_CHANNEL_ID_PATTERN = Regex("[0-9]{1,20}")
private val BOOST_RESERVED_SEGMENTS = setOf("boost", "c", "joinchat", "giftcode", "proxy", "socks")

/**
 * Pure URL parsing, slot classification, D-pad label formatting, and TDLib
 * error mapping for Telegram channel/supergroup boosts. Free of Android
 * imports so all link shapes and slot states are JVM unit-testable.
 */
object ChatBoostPolicy {
    /** Classification of a user's boost slot relative to a target chat. */
    enum class SlotState {
        FREE,
        APPLIED_HERE,
        REASSIGNABLE,
        LOCKED,
    }

    /** Pure representation of a TDLib [org.drinkless.tdlib.TdApi.ChatBoostSlot]. */
    data class BoostSlot(
        val slotId: Int,
        val currentlyBoostedChatId: Long = 0L,
        val startDate: Int = 0,
        val expirationDate: Int = 0,
        val cooldownUntilDate: Int = 0,
    )

    /**
     * Parse a Telegram boost link and return a normalized URL suitable for
     * `TdApi.GetChatBoostLinkInfo`, or null when [raw] is not a valid boost link.
     *
     * Accepts:
     * - `t.me/boost/<username>`, `telegram.me/boost/<username>` (with or without scheme / `www.`)
     * - `t.me/boost?c=<channel_id>`
     * - `t.me/<username>?boost`
     * - `t.me/c/<channel_id>?boost`
     * - `tg://boost?domain=<username>`, `tg://boost?channel=<id>`, `tg://boost?c=<id>`
     */
    fun parseBoostLink(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty() || url.any { it.isWhitespace() }) return null
        if (url.startsWith("tg://", ignoreCase = true)) {
            return parseTgBoostLink(url)
        }
        return parseHttpBoostLink(url)
    }

    /**
     * True when [raw] targets a Telegram boost route (`t.me/boost...`,
     * `telegram.me/boost...`, `tg://boost...`, or a Telegram link carrying
     * the `boost` query flag), even if malformed, so callers can show an
     * error instead of falling through to external intents or `@boost`.
     */
    fun isBoostRoute(raw: String?): Boolean {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty() || url.any { it.isWhitespace() }) return false
        if (url.startsWith("tg://", ignoreCase = true)) {
            return tgHostOf(url) == "boost"
        }
        val scheme = if (url.contains("://")) url.substringBefore("://").lowercase(Locale.US) else ""
        if (scheme.isNotEmpty() && scheme != "http" && scheme != "https") return false
        val rest = url.substringAfter("://", url)
        if (httpHostOf(rest) !in BOOST_TELEGRAM_HOSTS) return false
        val firstSegment = pathSegmentsOf(rest).firstOrNull()
        if (firstSegment.equals("boost", ignoreCase = true)) return true
        return hasBoostQueryParam(queryOf(rest))
    }

    /** Classify [slot] relative to [targetChatId] at [nowSeconds] (Unix epoch seconds). */
    fun classifySlot(
        slot: BoostSlot,
        targetChatId: Long,
        nowSeconds: Long,
    ): SlotState =
        when {
            slot.currentlyBoostedChatId == 0L -> SlotState.FREE
            slot.currentlyBoostedChatId == targetChatId -> SlotState.APPLIED_HERE
            slot.cooldownUntilDate.toLong() > nowSeconds -> SlotState.LOCKED
            else -> SlotState.REASSIGNABLE
        }

    /** Format a UTC unlock date/time for a slot cooldown timestamp. */
    fun formatUnlockDate(epochSeconds: Int): String {
        if (epochSeconds <= 0) return "later"
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(epochSeconds.toLong() * 1000L)) + " UTC"
    }

    /** Format a D-pad menu label for a boost slot. */
    fun slotLabel(
        slot: BoostSlot,
        state: SlotState,
        boostedChatTitle: String = "",
    ): String {
        val chatName = boostedChatTitle.trim().ifEmpty { "chat #${slot.currentlyBoostedChatId}" }
        return when (state) {
            SlotState.FREE -> "🚀 Slot #${slot.slotId}: Free — ready to boost"
            SlotState.APPLIED_HERE -> "✅ Slot #${slot.slotId}: Already boosting this chat"
            SlotState.REASSIGNABLE -> "🔄 Slot #${slot.slotId}: Reassign from $chatName"
            SlotState.LOCKED -> "🔒 Slot #${slot.slotId}: Locked until ${formatUnlockDate(slot.cooldownUntilDate)} ($chatName)"
        }
    }

    /** Confirmation prompt body shown before calling `TdApi.BoostChat`. */
    fun confirmBoostText(
        targetChatTitle: String,
        slot: BoostSlot,
        state: SlotState,
        previousChatTitle: String = "",
    ): String {
        val target = targetChatTitle.trim().ifEmpty { "this chat" }
        return if (state == SlotState.REASSIGNABLE) {
            val previous = previousChatTitle.trim().ifEmpty { "chat #${slot.currentlyBoostedChatId}" }
            "Move boost slot #${slot.slotId} from $previous to $target? $previous will lose this boost."
        } else {
            "Apply boost slot #${slot.slotId} to $target?"
        }
    }

    /** Map TDLib boost errors to clear plain-text messages. */
    fun formatError(rawError: String?): String {
        val trimmed = rawError?.trim().orEmpty()
        if (trimmed.isEmpty()) return "Could not complete boost action."
        val upper = trimmed.uppercase(Locale.US)
        val mapped = BOOST_ERROR_MESSAGES.firstOrNull { (keys, _) -> keys.any { upper.contains(it) } }?.second
        return mapped ?: TdlibErrorPolicy.formatUserError(0, trimmed, "Could not complete boost action.")
    }
}

private val BOOST_ERROR_MESSAGES =
    listOf(
        listOf("PREMIUM_ACCOUNT_REQUIRED", "BOOSTS_EMPTY", "NO_BOOST_SLOTS") to
            "Telegram Premium is required to boost channels.",
        listOf("BOOST_NOT_MODIFIED") to
            "This boost slot is already applied to this chat.",
        listOf("COOLDOWN", "BOOST_WAIT", "BOOSTS_REQUIRED") to
            "This boost slot is still on cooldown.",
        listOf("CHAT_INVALID", "CHANNEL_INVALID", "PEER_ID_INVALID", "NOT_FOUND") to
            "This chat cannot be boosted or was not found.",
        listOf("INVALID") to
            "This boost link is invalid or no longer exists.",
    )

private fun parseTgBoostLink(url: String): String? {
    if (tgHostOf(url) != "boost") return null
    val query = url.substringAfter('?', "").substringBefore('#')
    val domain = queryParam(query, "domain")?.trim()
    if (domain != null && BOOST_USERNAME_PATTERN.matches(domain)) {
        return "tg://boost?domain=$domain"
    }
    val channel = (queryParam(query, "channel") ?: queryParam(query, "c"))?.trim()
    if (channel != null && BOOST_CHANNEL_ID_PATTERN.matches(channel)) {
        return "tg://boost?channel=$channel"
    }
    return null
}

private fun parseHttpBoostLink(url: String): String? {
    val scheme = if (url.contains("://")) url.substringBefore("://").lowercase(Locale.US) else ""
    if (scheme.isNotEmpty() && scheme != "http" && scheme != "https") return null
    val rest = url.substringAfter("://", url)
    if (httpHostOf(rest) !in BOOST_TELEGRAM_HOSTS) return null
    val segments = pathSegmentsOf(rest)
    val query = queryOf(rest)
    if (segments.isEmpty()) return null
    if (segments[0].equals("boost", ignoreCase = true)) {
        return parseBoostPathSegments(segments, query)
    }
    if (!hasBoostQueryParam(query)) return null
    return parseBoostQuerySegments(segments)
}

private fun parseBoostPathSegments(
    segments: List<String>,
    query: String,
): String? {
    if (segments.size == 2 && BOOST_USERNAME_PATTERN.matches(segments[1])) {
        return "https://t.me/boost/${segments[1]}"
    }
    if (segments.size == 1) {
        val channelId = queryParam(query, "c")?.trim()
        if (channelId != null && BOOST_CHANNEL_ID_PATTERN.matches(channelId)) {
            return "https://t.me/boost?c=$channelId"
        }
    }
    return null
}

private fun parseBoostQuerySegments(segments: List<String>): String? {
    if (segments.size == 1) {
        val username = segments[0]
        if (username.lowercase(Locale.US) !in BOOST_RESERVED_SEGMENTS && BOOST_USERNAME_PATTERN.matches(username)) {
            return "https://t.me/$username?boost"
        }
    }
    if (segments.size == 2 && segments[0].equals("c", ignoreCase = true)) {
        val channelId = segments[1]
        if (BOOST_CHANNEL_ID_PATTERN.matches(channelId)) {
            return "https://t.me/c/$channelId?boost"
        }
    }
    return null
}

private fun tgHostOf(url: String): String =
    url
        .substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .lowercase(Locale.US)

private fun httpHostOf(rest: String): String =
    rest
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringAfter('@')
        .substringBefore(':')
        .lowercase(Locale.US)

private fun pathSegmentsOf(rest: String): List<String> =
    rest
        .substringAfter('/', "")
        .substringBefore('?')
        .substringBefore('#')
        .split('/')
        .filter { it.isNotEmpty() }

private fun queryOf(rest: String): String = rest.substringAfter('?', "").substringBefore('#')

private fun hasBoostQueryParam(query: String): Boolean {
    if (query.isEmpty()) return false
    return query.split('&').any { pair ->
        pair.substringBefore('=').equals("boost", ignoreCase = true)
    }
}

private fun queryParam(
    query: String,
    name: String,
): String? {
    if (query.isEmpty()) return null
    return query
        .split('&')
        .firstNotNullOfOrNull { pair ->
            val key = pair.substringBefore('=')
            if (key.equals(name, ignoreCase = true)) pair.substringAfter('=', "") else null
        }
}
