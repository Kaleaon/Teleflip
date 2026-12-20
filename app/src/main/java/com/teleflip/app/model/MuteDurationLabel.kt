package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

/**
 * Display label for how long a
 * chat stays muted (slice 410).
 * TdApi.ChatNotificationSettings
 * .muteFor (seconds left before
 * notifications unmute) was only
 * copied around inside the mute
 * flow, so the mute badge never
 * said whether the mute ends in
 * an hour or never. Stored
 * positive-only as
 * muteUntilEpochSeconds (muteFor
 * converted to an expiry at
 * receipt, only when the chat
 * does not use the default), so
 * unknown, default/scope mute,
 * unmuted, or an expiry already
 * past renders nothing and the
 * label counts down instead of
 * going stale in the cache.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object MuteDurationLabel {
    /** Expiry epoch seconds for a custom mute, or 0 when none. */
    fun untilEpochSeconds(
        s: TdApi.ChatNotificationSettings?,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Long = if (s == null || s.useDefaultMuteFor || s.muteFor <= 0) 0L else nowSeconds + s.muteFor.toLong()

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        muteUntilEpochSeconds: Long,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(muteUntilEpochSeconds, nowSeconds)?.let { " · muted $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(
        muteUntilEpochSeconds: Long,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(muteUntilEpochSeconds, nowSeconds)?.let { "notifications muted $it" }

    private fun remaining(
        muteUntilEpochSeconds: Long,
        nowSeconds: Long,
    ): String? {
        val seconds = muteUntilEpochSeconds - nowSeconds
        return when {
            seconds <= 0L -> null
            seconds >= INDEFINITE_SECONDS -> "indefinitely"
            seconds < 60L -> "for ${unit(seconds, "second")}"
            seconds < 3600L -> "for ${unit(ceilDiv(seconds, 60L), "minute")}"
            seconds < 86400L -> "for ${unit(ceilDiv(seconds, 3600L), "hour")}"
            seconds < 31L * 86400L -> "for ${unit(ceilDiv(seconds, 86400L), "day")}"
            else -> "for ${unit(ceilDiv(seconds, 604800L), "week")}"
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

    // A year or more (the toggle's
    // default mute, and forever
    // mutes far beyond it) reads as
    // indefinite, not as a count.
    private const val INDEFINITE_SECONDS: Long = 365L * 86400L
}
