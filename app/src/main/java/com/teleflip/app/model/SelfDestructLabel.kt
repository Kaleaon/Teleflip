package com.teleflip.app.model

import kotlin.math.ceil

/**
 * Display label for a message's self-destruct countdown.
 * TDLib carries it in `Message.selfDestructIn`: seconds
 * left before the self-destruct timer expires, 0 when
 * self-destruction isn't scheduled yet. The timer total
 * was already shown, but the time actually left was
 * dropped, so an opened disappearing message gave no
 * sign how long it had. Display only.
 */
object SelfDestructLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · self-destructs in 12 seconds" — or null when
     * no countdown is running. Shows the largest whole
     * unit, rounded up so the time left is never
     * understated.
     */
    fun metaSuffix(selfDestructInSeconds: Double): String? =
        remaining(selfDestructInSeconds)?.let {
            " · self-destructs in $it"
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(selfDestructInSeconds: Double): String? =
        remaining(selfDestructInSeconds)?.let {
            "self-destructs in $it"
        }

    private fun remaining(selfDestructInSeconds: Double): String? {
        if (selfDestructInSeconds <= 0.0 || selfDestructInSeconds.isNaN()) {
            return null
        }
        val seconds = ceil(selfDestructInSeconds).toLong()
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
