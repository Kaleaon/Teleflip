// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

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
    private const val SECONDS_PER_DAY = 86_400L
    private const val PATTERN_SAME_YEAR = "EEE, MMM d"
    private const val PATTERN_OTHER_YEAR = "MMM d, yyyy"

    private val sameYearFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()
    private val otherYearFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()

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
        if (previousDateSeconds == dateSeconds) return null
        val epochDay = epochDayOf(dateSeconds, zone)
        if (previousDateSeconds > 0 && epochDayOf(previousDateSeconds, zone) == epochDay) {
            return null
        }
        val todayEpochDay = today.toEpochDay()
        return when (epochDay) {
            todayEpochDay -> "Today"
            todayEpochDay - 1L -> "Yesterday"
            else -> {
                val day = LocalDate.ofEpochDay(epochDay)
                day.format(formatterFor(sameYear = day.year == today.year, locale = locale))
            }
        }
    }

    internal fun formatterFor(
        sameYear: Boolean,
        locale: Locale,
    ): DateTimeFormatter {
        val cache = if (sameYear) sameYearFormatters else otherYearFormatters
        val cached = cache[locale]
        if (cached != null) return cached
        val pattern = if (sameYear) PATTERN_SAME_YEAR else PATTERN_OTHER_YEAR
        val created = DateTimeFormatter.ofPattern(pattern, locale)
        return cache.putIfAbsent(locale, created) ?: created
    }

    private fun epochDayOf(
        dateSeconds: Int,
        zone: ZoneId,
    ): Long {
        val epochSec = dateSeconds.toLong()
        val rules = zone.rules
        val offsetSeconds =
            if (rules.isFixedOffset) {
                rules.getOffset(Instant.EPOCH).totalSeconds
            } else {
                rules.getOffset(Instant.ofEpochSecond(epochSec)).totalSeconds
            }
        return Math.floorDiv(epochSec + offsetSeconds, SECONDS_PER_DAY)
    }
}
