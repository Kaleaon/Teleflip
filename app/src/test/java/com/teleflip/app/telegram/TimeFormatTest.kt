// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Phone-clock-format times (phase109): the same instant renders 24-hour
 * or 12-hour per the flag, with the midnight / noon edges pinned.
 * The locale is pinned to US so the `a` marker is deterministic.
 */
class TimeFormatTest {
    private var savedLocale: Locale = Locale.getDefault()

    private fun millis(
        hour: Int,
        minute: Int,
    ): Long = LocalDateTime.of(2026, 12, 2, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before
    fun pinLocale() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(savedLocale)
    }

    @Test
    fun twentyFourHourRendersAsBefore() {
        assertEquals("09:00", formatTimeOfDay(millis(9, 0), true))
        assertEquals("21:30", formatTimeOfDay(millis(21, 30), true))
        assertEquals("00:00", formatTimeOfDay(millis(0, 0), true))
        assertEquals("12:00", formatTimeOfDay(millis(12, 0), true))
    }

    @Test
    fun twelveHourRendersWithoutLeadingZero() {
        assertEquals("9:00 AM", formatTimeOfDay(millis(9, 0), false))
        assertEquals("9:30 PM", formatTimeOfDay(millis(21, 30), false))
    }

    @Test
    fun twelveHourMidnightIsTwelveAm() {
        assertEquals("12:00 AM", formatTimeOfDay(millis(0, 0), false))
    }

    @Test
    fun twelveHourNoonIsTwelvePm() {
        assertEquals("12:00 PM", formatTimeOfDay(millis(12, 0), false))
    }

    @Test
    fun sameInstantDiffersPerFlag() {
        assertNotEquals(formatTimeOfDay(millis(21, 30), true), formatTimeOfDay(millis(21, 30), false))
    }
}
