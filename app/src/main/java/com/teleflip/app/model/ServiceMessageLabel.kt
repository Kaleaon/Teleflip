// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Service-message labels (parity §3.4, Dec 16 2026): a set of
 * common TDLib service contents had no branch in
 * MessageExtractFlow.extractMessageText, so each rendered as the
 * bare "[Message]" placeholder — auto-delete changes, theme and
 * background changes, group upgrades, expired self-destruct media,
 * video-chat start/end/schedule, and friends were
 * indistinguishable in the conversation, the chat list, and
 * notifications. This pure core owns the parameterized wording;
 * MessageExtractFlow supplies the TDLib fields. Pure: no Android
 * or TDLib classes, plain-JUnit testable.
 */
object ServiceMessageLabel {
    /**
     * Auto-delete timer change. A non-positive period means the
     * timer was turned off; whole days/weeks/months read as such,
     * anything else falls back to hours/minutes/seconds so the
     * label never claims a rounder period than was set.
     */
    fun autoDeleteLabel(periodSeconds: Int): String {
        if (periodSeconds <= 0) return "⏱️ [Auto-delete turned off]"
        val period =
            when {
                periodSeconds % MONTH_SECONDS == 0 -> plural(periodSeconds / MONTH_SECONDS, "month")
                periodSeconds % WEEK_SECONDS == 0 -> plural(periodSeconds / WEEK_SECONDS, "week")
                periodSeconds % DAY_SECONDS == 0 -> plural(periodSeconds / DAY_SECONDS, "day")
                periodSeconds % HOUR_SECONDS == 0 -> plural(periodSeconds / HOUR_SECONDS, "hour")
                periodSeconds % MINUTE_SECONDS == 0 -> plural(periodSeconds / MINUTE_SECONDS, "minute")
                else -> plural(periodSeconds, "second")
            }
        return "⏱️ [Auto-delete set to $period]"
    }

    /** Forum topic hidden/shown toggle (the General topic). */
    fun forumTopicHiddenLabel(isHidden: Boolean): String = if (isHidden) "🧵 [Topic hidden]" else "🧵 [Topic shown]"

    /** Protected-content (no forwarding/saving) toggle. */
    fun protectedContentLabel(isProtected: Boolean): String =
        if (isProtected) {
            "🔒 [Protected content turned on]"
        } else {
            "🔓 [Protected content turned off]"
        }

    /** Game score service message; a negative score is not a score. */
    fun gameScoreLabel(score: Int): String = if (score >= 0) "🎮 [Game score: $score]" else "🎮 [Game score]"

    /**
     * Video chat ended. A non-positive duration means TDLib did
     * not report one, so no length is claimed.
     */
    fun videoChatEndedLabel(durationSeconds: Int): String {
        if (durationSeconds <= 0) return "📹 [Video chat ended]"
        val hours = durationSeconds / HOUR_SECONDS
        val minutes = (durationSeconds % HOUR_SECONDS) / MINUTE_SECONDS
        val seconds = durationSeconds % MINUTE_SECONDS
        val length =
            when {
                hours > 0 -> "${hours}h ${minutes}m"
                minutes > 0 -> "${minutes}m ${seconds}s"
                else -> "${seconds}s"
            }
        return "📹 [Video chat ended • $length]"
    }

    private fun plural(
        count: Int,
        unit: String,
    ): String = if (count == 1) "1 $unit" else "$count ${unit}s"

    private const val MINUTE_SECONDS: Int = 60
    private const val HOUR_SECONDS: Int = 60 * MINUTE_SECONDS
    private const val DAY_SECONDS: Int = 24 * HOUR_SECONDS
    private const val WEEK_SECONDS: Int = 7 * DAY_SECONDS
    private const val MONTH_SECONDS: Int = 30 * DAY_SECONDS
}
