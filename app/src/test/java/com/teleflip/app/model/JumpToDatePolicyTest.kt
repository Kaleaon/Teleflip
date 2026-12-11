// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

class JumpToDatePolicyTest {
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    // 2026-12-10 17:30:00 UTC.
    private val nowMillis: Long = 1_796_923_800_000L

    @Test
    fun presetsAreNearestFirst() {
        assertEquals(
            listOf(1, 7, 30, 90, 180, 365),
            JumpToDatePolicy.PRESETS.map { it.daysAgo },
        )
    }

    @Test
    fun presetLandsAtStartOfThatDay() {
        // Yesterday from 2026-12-10 is 2026-12-09 00:00 UTC.
        val yesterday = JumpToDatePolicy.PRESETS.first()
        assertEquals(1_796_774_400, JumpToDatePolicy.presetEpochSec(yesterday, nowMillis, utc))
    }

    @Test
    fun parsesTypedDateAtStartOfDay() {
        // 2026-01-15 00:00 UTC.
        assertEquals(1_768_435_200, JumpToDatePolicy.parseDateInput("20260115", nowMillis, utc))
        assertEquals(1_768_435_200, JumpToDatePolicy.parseDateInput(" 20260115 ", nowMillis, utc))
    }

    @Test
    fun rejectsMalformedInput() {
        assertNull(JumpToDatePolicy.parseDateInput("", nowMillis, utc))
        assertNull(JumpToDatePolicy.parseDateInput("2026-01-15", nowMillis, utc))
        assertNull(JumpToDatePolicy.parseDateInput("2026115", nowMillis, utc))
        assertNull(JumpToDatePolicy.parseDateInput("abcdefgh", nowMillis, utc))
    }

    @Test
    fun rejectsImpossibleAndOutOfRangeDates() {
        assertNull(JumpToDatePolicy.parseDateInput("20260230", nowMillis, utc))
        assertNull(JumpToDatePolicy.parseDateInput("20261301", nowMillis, utc))
        assertNull(JumpToDatePolicy.parseDateInput("20120101", nowMillis, utc))
        // Tomorrow relative to the fixed now.
        assertNull(JumpToDatePolicy.parseDateInput("20261211", nowMillis, utc))
    }
}
