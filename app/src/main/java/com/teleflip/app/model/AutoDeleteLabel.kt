package com.teleflip.app.model

import kotlin.math.ceil

/**
 * Display label for a message's auto-delete timer. TDLib
 * carries it in `Message.autoDeleteIn` (seconds until the
 * message deletes itself, 0 when it never does); the value
 * was dropped everywhere, so a disappearing message looked
 * permanent until it vanished. Display only.
 */
object AutoDeleteLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · deletes in 2 days" — or null when the message
     * does not auto-delete. Shows the largest whole unit,
     * rounded up so the time left is never understated.
     */
    fun metaSuffix(autoDeleteInSeconds: Double): String? = remaining(autoDeleteInSeconds)?.let { " · deletes in $it" }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(autoDeleteInSeconds: Double): String? =
        remaining(autoDeleteInSeconds)?.let {
            "auto-deletes in $it"
        }

    private fun remaining(autoDeleteInSeconds: Double): String? {
        if (autoDeleteInSeconds <= 0.0 || autoDeleteInSeconds.isNaN()) {
            return null
        }
        val seconds = ceil(autoDeleteInSeconds).toLong()
        return when {
            seconds < 60L -> unit(seconds, "second")
            seconds < 3600L -> unit(ceilDiv(seconds, 60L), "minute")
            seconds < 86400L -> unit(ceilDiv(seconds, 3600L), "hour")
            seconds < 604800L -> unit(ceilDiv(seconds, 86400L), "day")
            else -> unit(ceilDiv(seconds, 604800L), "week")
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
