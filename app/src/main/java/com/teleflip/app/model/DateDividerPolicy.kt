// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Date dividers between days in the message list (Joe,
 * Dec 18 2026). The first message of each calendar day
 * carries a divider header above its bubble — "Today",
 * "Yesterday", or the date — rendered inside the message
 * row so adapter positions, D-pad focus order and scroll
 * anchors are unchanged, and the divider itself never takes
 * focus. Unknown dates (0, e.g. local echoes and legacy
 * cache rows) get no divider and do not reset the day.
 * Display only: rendering a divider never marks read.
 * Pure: today/zone/locale arrive as parameters, plain-JUnit
 * testable.
 */
object DateDividerPolicy {
    /**
     * Divider label for a message sent at [dateSeconds]
     * (epoch seconds) following one sent at
     * [previousDateSeconds], or null when no divider shows:
     * unknown date, or same calendar day as the previous
     * message. A previous date of 0 means first in list, so
     * the day header shows.
     */
    fun dividerLabel(
        previousDateSeconds: Int,
        dateSeconds: Int,
        today: LocalDate,
        zone: ZoneId,
        locale: Locale = Locale.US,
    ): String? {
        if (dateSeconds <= 0) return null
        val day = dayOf(dateSeconds, zone)
        if (previousDateSeconds > 0 && dayOf(previousDateSeconds, zone) == day) {
            return null
        }
        return when (day) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> {
                val pattern = if (day.year == today.year) "EEE, MMM d" else "MMM d, yyyy"
                day.format(DateTimeFormatter.ofPattern(pattern, locale))
            }
        }
    }

    private fun dayOf(
        dateSeconds: Int,
        zone: ZoneId,
    ): LocalDate = Instant.ofEpochSecond(dateSeconds.toLong()).atZone(zone).toLocalDate()
}
