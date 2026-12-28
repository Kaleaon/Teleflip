package com.teleflip.app.model

import com.teleflip.app.R

object EmojiStatusExpiryLabel {
    fun metaSuffix(
        expirationDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): UiText? = remaining(expirationDate, nowSeconds)?.let { UiText.resource(R.string.label_emoji_status_ends_meta, it) }

    fun contentDescription(
        expirationDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): UiText? = remaining(expirationDate, nowSeconds)?.let { UiText.resource(R.string.label_emoji_status_ends_cd, it) }

    private fun remaining(
        expirationDate: Int,
        nowSeconds: Long,
    ): UiText? {
        val seconds = expirationDate.toLong() - nowSeconds
        return when {
            expirationDate <= 0 || seconds <= 0L -> null
            seconds < 3600L -> inDuration(ceilDiv(seconds, 60L), R.plurals.label_duration_minutes)
            seconds < 86400L -> inDuration(ceilDiv(seconds, 3600L), R.plurals.label_duration_hours)
            else -> inDuration(ceilDiv(seconds, 86400L), R.plurals.label_duration_days)
        }
    }

    private fun ceilDiv(
        value: Long,
        divisor: Long,
    ): Long = (value + divisor - 1L) / divisor

    private fun inDuration(
        count: Long,
        pluralRes: Int,
    ): UiText =
        UiText.resource(
            R.string.label_duration_in,
            UiText.plural(pluralRes, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), count),
        )
}
