package com.teleflip.app.model

/**
 * Display label for when a chat's
 * emoji status expires (slice 479).
 * TDLib carries it on
 * `TdApi.EmojiStatus.expirationDate`
 * (epoch seconds, 0 when the status
 * does not expire); only whether a
 * status is set was folded, so a
 * status ending tomorrow looked like
 * a permanent one. Stored
 * positive-only as
 * emojiStatusExpirationDate, so 0
 * (unknown, no status, or no expiry)
 * and an expiry already past render
 * nothing and the label counts down
 * instead of going stale in the
 * cache. Display only; rendering it
 * never marks anything read.
 */
object EmojiStatusExpiryLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        expirationDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(expirationDate, nowSeconds)?.let { " · emoji status ends $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(
        expirationDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(expirationDate, nowSeconds)?.let { "emoji status ends $it" }

    private fun remaining(
        expirationDate: Int,
        nowSeconds: Long,
    ): String? {
        val seconds = expirationDate.toLong() - nowSeconds
        return when {
            expirationDate <= 0 || seconds <= 0L -> null
            seconds < 3600L -> "in ${unit(ceilDiv(seconds, 60L), "minute")}"
            seconds < 86400L -> "in ${unit(ceilDiv(seconds, 3600L), "hour")}"
            else -> "in ${unit(ceilDiv(seconds, 86400L), "day")}"
        }
    }

    private fun ceilDiv(
        value: Long,
        divisor: Long,
    ): Long = (value + divisor - 1L) / divisor

    private fun unit(
        count: Long,
        name: String,
    ): String = if (count == 1L) "1 $name" else "$count ${name}s"
}
