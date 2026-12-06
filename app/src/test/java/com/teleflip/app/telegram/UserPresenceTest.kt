// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/**
 * Presence text rules (queue item 1: online status must be accurate):
 * every UserStatus variant maps to exactly one plain-language line, and
 * offline statuses carry their real last-seen moment instead of a bare
 * "Offline".
 */
class UserPresenceTest {
    // Fixed "now": 2026-12-02 12:00 local, so today/yesterday boundaries are stable.
    private val nowMillis: Long =
        LocalDateTime
            .of(2026, 12, 2, 12, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    private val today0900: Int =
        (
            LocalDateTime
                .of(2026, 12, 2, 9, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .epochSecond
        ).toInt()
    private val yesterday2130: Int =
        (
            LocalDateTime
                .of(2026, 12, 1, 21, 30)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .epochSecond
        ).toInt()
    private val lastWeek: Int =
        (
            LocalDateTime
                .of(2026, 11, 25, 18, 15)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .epochSecond
        ).toInt()
    private val lastYear: Int =
        (
            LocalDateTime
                .of(2025, 6, 10, 8, 5)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .epochSecond
        ).toInt()

    private var savedLocale: Locale = Locale.getDefault()

    @Before
    fun pinLocale() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(savedLocale)
    }

    private fun timeOf(
        millis: Long,
        is24Hour: Boolean,
    ): String = formatTimeOfDay(millis, is24Hour)

    @Test
    fun onlineMapsToOnline() {
        assertEquals("Online", userStatusText(TdApi.UserStatusOnline(0), nowMillis, true))
        assertTrue(isUserOnline(TdApi.UserStatusOnline(0)))
    }

    @Test
    fun offlineTodayShowsTodayAtTime() {
        assertEquals("Last seen today at 09:00", userStatusText(TdApi.UserStatusOffline(today0900), nowMillis, true))
    }

    @Test
    fun offlineYesterdayShowsYesterdayAtTime() {
        assertEquals("Last seen yesterday at 21:30", userStatusText(TdApi.UserStatusOffline(yesterday2130), nowMillis, true))
    }

    @Test
    fun offlineTodayTwelveHourShowsAm() {
        assertEquals("Last seen today at 9:00 AM", userStatusText(TdApi.UserStatusOffline(today0900), nowMillis, false))
    }

    @Test
    fun offlineYesterdayTwelveHourShowsPm() {
        assertEquals("Last seen yesterday at 9:30 PM", userStatusText(TdApi.UserStatusOffline(yesterday2130), nowMillis, false))
    }

    @Test
    fun offlineSameYearShowsMonthDayAtTime() {
        val day = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(lastWeek.toLong() * 1000L))
        val expected = "Last seen $day at ${timeOf(lastWeek.toLong() * 1000L, true)}"
        assertEquals(expected, userStatusText(TdApi.UserStatusOffline(lastWeek), nowMillis, true))
    }

    @Test
    fun offlineOtherYearShowsFullDate() {
        val day = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(lastYear.toLong() * 1000L))
        val expected = "Last seen $day at ${timeOf(lastYear.toLong() * 1000L, true)}"
        assertEquals(expected, userStatusText(TdApi.UserStatusOffline(lastYear), nowMillis, true))
    }

    @Test
    fun offlineWithNoTimestampIsJustOffline() {
        assertEquals("Offline", userStatusText(TdApi.UserStatusOffline(0), nowMillis, true))
        assertFalse(isUserOnline(TdApi.UserStatusOffline(today0900)))
        assertNull(lastSeenMillis(TdApi.UserStatusOnline(0)))
    }

    @Test
    fun coarseStatusesKeepTheirLabels() {
        assertEquals("Last seen recently", userStatusText(TdApi.UserStatusRecently(false), nowMillis, true))
        assertEquals("Last seen within a week", userStatusText(TdApi.UserStatusLastWeek(false), nowMillis, true))
        assertEquals("Last seen within a month", userStatusText(TdApi.UserStatusLastMonth(false), nowMillis, true))
    }

    @Test
    fun nullStatusIsOffline() {
        assertEquals("Offline", userStatusText(null, nowMillis, true))
        assertFalse(isUserOnline(null))
        assertNull(lastSeenMillis(null))
    }

    @Test
    fun lastSeenMillisConvertsSecondsToMillis() {
        assertEquals(today0900.toLong() * 1000L, lastSeenMillis(TdApi.UserStatusOffline(today0900)))
        assertEquals(yesterday2130.toLong() * 1000L, lastSeenMillis(TdApi.UserStatusOffline(yesterday2130)))
    }

    @Test
    fun formatLastSeenMillisMatchesSecondsForm() {
        assertEquals(
            formatLastSeen(today0900, nowMillis, true),
            formatLastSeenMillis(today0900.toLong() * 1000L, nowMillis, true),
        )
    }
}
