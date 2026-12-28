package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

object MuteDurationLabel {
    fun untilEpochSeconds(
        s: TdApi.ChatNotificationSettings?,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Long = if (s == null || s.useDefaultMuteFor || s.muteFor <= 0) 0L else nowSeconds + s.muteFor.toLong()

    fun metaSuffix(
        muteUntilEpochSeconds: Long,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): UiText? = remaining(muteUntilEpochSeconds, nowSeconds)?.let { UiText.resource(R.string.label_mute_duration_meta, it) }

    fun contentDescription(
        muteUntilEpochSeconds: Long,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): UiText? = remaining(muteUntilEpochSeconds, nowSeconds)?.let { UiText.resource(R.string.label_mute_duration_cd, it) }

    private fun remaining(
        muteUntilEpochSeconds: Long,
        nowSeconds: Long,
    ): UiText? {
        val seconds = muteUntilEpochSeconds - nowSeconds
        return when {
            seconds <= 0L -> null
            seconds >= INDEFINITE_SECONDS -> UiText.resource(R.string.label_mute_indefinitely)
            seconds < 60L -> forDuration(seconds, R.plurals.label_duration_seconds)
            seconds < 3600L -> forDuration(ceilDiv(seconds, 60L), R.plurals.label_duration_minutes)
            seconds < 86400L -> forDuration(ceilDiv(seconds, 3600L), R.plurals.label_duration_hours)
            seconds < 31L * 86400L -> forDuration(ceilDiv(seconds, 86400L), R.plurals.label_duration_days)
            else -> forDuration(ceilDiv(seconds, 604800L), R.plurals.label_duration_weeks)
        }
    }

    private fun ceilDiv(
        value: Long,
        divisor: Long,
    ): Long = (value + divisor - 1L) / divisor

    private fun forDuration(
        count: Long,
        pluralRes: Int,
    ): UiText =
        UiText.resource(
            R.string.label_duration_for,
            UiText.plural(pluralRes, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), count),
        )

    private const val INDEFINITE_SECONDS: Long = 365L * 86400L
}
