// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Audio seek helpers (phase110 step 1): the ±5s step clamps at both
 * ends of a known duration and only at the start when the duration
 * is unknown; the elapsed/total rendering is durations, not clock
 * times, with hours folded into minutes.
 */
class PlaybackSeekTest {
    @Test
    fun seekForwardAndBackWithinDuration() {
        assertEquals(88_000, seekTarget(83_000, 296_000, 5_000))
        assertEquals(78_000, seekTarget(83_000, 296_000, -5_000))
    }

    @Test
    fun seekClampsAtDurationEnd() {
        assertEquals(296_000, seekTarget(295_000, 296_000, 5_000))
        assertEquals(296_000, seekTarget(296_000, 296_000, 5_000))
    }

    @Test
    fun seekClampsAtStart() {
        assertEquals(0, seekTarget(2_000, 296_000, -5_000))
        assertEquals(0, seekTarget(0, 296_000, -5_000))
    }

    @Test
    fun seekWithUnknownDurationClampsOnlyAtStart() {
        assertEquals(88_000, seekTarget(83_000, 0, 5_000))
        assertEquals(0, seekTarget(2_000, -1, -5_000))
    }

    @Test
    fun seekZeroDeltaIsIdentity() {
        assertEquals(83_000, seekTarget(83_000, 296_000, 0))
    }

    @Test
    fun seekNegativeCurrentClampsToZero() {
        assertEquals(0, seekTarget(-100, 296_000, 0))
        assertEquals(5_000, seekTarget(-100, 0, 5_000))
    }

    @Test
    fun formatElapsedTotalRendersMinutesAndSeconds() {
        assertEquals("0:00 / 0:42", formatElapsedTotal(0, 42_000))
        assertEquals("1:23 / 4:56", formatElapsedTotal(83_000, 296_000))
    }

    @Test
    fun formatElapsedTotalFoldsHoursIntoMinutes() {
        assertEquals("65:00 / 65:00", formatElapsedTotal(3_900_000, 3_900_000))
    }

    @Test
    fun formatElapsedTotalWithUnknownTotal() {
        assertEquals("1:23 / 0:00", formatElapsedTotal(83_000, 0))
    }
}
