package com.teleflip.app.model

import com.teleflip.app.R
import kotlin.math.ceil

object SelfDestructLabel {
    fun metaSuffix(selfDestructInSeconds: Double): UiText? = remaining(selfDestructInSeconds)?.let { UiText.resource(R.string.label_self_destruct_meta, it) }

    fun contentDescription(selfDestructInSeconds: Double): UiText? {
        return remaining(selfDestructInSeconds)?.let { UiText.resource(R.string.label_self_destruct_cd, it) }
    }

    private fun remaining(selfDestructInSeconds: Double): UiText? {
        if (selfDestructInSeconds <= 0.0 || selfDestructInSeconds.isNaN()) {
            return null
        }
        val seconds = ceil(selfDestructInSeconds).toLong()
        return when {
            seconds < 60L -> durationUnit(seconds, R.plurals.label_duration_seconds)
            seconds < 3600L -> durationUnit(ceilDiv(seconds, 60L), R.plurals.label_duration_minutes)
            seconds < 86400L -> durationUnit(ceilDiv(seconds, 3600L), R.plurals.label_duration_hours)
            seconds < 604800L -> durationUnit(ceilDiv(seconds, 86400L), R.plurals.label_duration_days)
            else -> durationUnit(ceilDiv(seconds, 604800L), R.plurals.label_duration_weeks)
        }
    }

    private fun ceilDiv(
        value: Long,
        divisor: Long,
    ): Long = (value + divisor - 1L) / divisor

    private fun durationUnit(
        count: Long,
        pluralRes: Int,
    ): UiText = UiText.plural(pluralRes, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), count)
}
