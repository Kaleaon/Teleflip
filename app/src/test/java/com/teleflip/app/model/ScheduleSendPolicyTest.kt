package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class ScheduleSendPolicyTest {
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    // 2026-12-10 17:30:00 UTC
    private val nowMillis: Long = 1_796_923_800_000L

    private fun chat(
        type: ChatType,
        isSecretChat: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = 1L,
            title = "Test",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = type,
            avatarLetters = "T",
            isSecretChat = isSecretChat,
        )

    @Test
    fun supportsSendWhenOnlineForNonSecretDirectChat() {
        assertTrue(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.DIRECT)))
    }

    @Test
    fun hidesSendWhenOnlineForSecretDirectChat() {
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.DIRECT, isSecretChat = true)))
    }

    @Test
    fun hidesSendWhenOnlineForGroupChannelAndBot() {
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.GROUP)))
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.CHANNEL)))
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.BOT)))
    }

    @Test
    fun parsesValidFutureDateAndTime() {
        val result = ScheduleSendPolicy.parseDateTime("20261222", "0830", nowMillis, utc)
        assertTrue(result is ScheduleSendPolicy.DateTimeParseResult.Valid)
        val cal =
            Calendar.getInstance(utc).apply {
                clear()
                set(2026, Calendar.DECEMBER, 22, 8, 30, 0)
            }
        assertEquals((cal.timeInMillis / 1000L).toInt(), (result as ScheduleSendPolicy.DateTimeParseResult.Valid).epochSec)
    }

    @Test
    fun acceptsLeapDayInLeapYearAndRejectsNonLeapYear() {
        val feb2028Now =
            Calendar.getInstance(utc).apply {
                clear()
                set(2028, Calendar.FEBRUARY, 1, 10, 0, 0)
            }.timeInMillis
        val validLeap = ScheduleSendPolicy.parseDateTime("20280229", "0915", feb2028Now, utc)
        assertTrue(validLeap is ScheduleSendPolicy.DateTimeParseResult.Valid)

        val feb2026Now =
            Calendar.getInstance(utc).apply {
                clear()
                set(2026, Calendar.FEBRUARY, 1, 10, 0, 0)
            }.timeInMillis
        val invalidNonLeap = ScheduleSendPolicy.parseDateTime("20260229", "0915", feb2026Now, utc)
        assertTrue(invalidNonLeap is ScheduleSendPolicy.DateTimeParseResult.Invalid)
    }

    @Test
    fun rejectsInvalidCalendarDatesAndMalformedInputs() {
        val invalidDates = listOf("", "2026-12-22", "2026122", "abcdefgh", "20260230", "20260431", "20261301", "20260010")
        invalidDates.forEach { badDate ->
            val result = ScheduleSendPolicy.parseDateTime(badDate, "0830", nowMillis, utc)
            assertTrue("Expected invalid for date '$badDate'", result is ScheduleSendPolicy.DateTimeParseResult.Invalid)
        }
    }

    @Test
    fun rejectsInvalidClockTimesOutside0000To2359() {
        val invalidTimes = listOf("", "830", "08:30", "2400", "2360", "2500", "9999", "abcd")
        invalidTimes.forEach { badTime ->
            val result = ScheduleSendPolicy.parseDateTime("20261222", badTime, nowMillis, utc)
            assertTrue("Expected invalid for time '$badTime'", result is ScheduleSendPolicy.DateTimeParseResult.Invalid)
        }

        // Boundaries 0000 and 2359 on a future date are valid.
        assertTrue(ScheduleSendPolicy.parseDateTime("20261222", "0000", nowMillis, utc) is ScheduleSendPolicy.DateTimeParseResult.Valid)
        assertTrue(ScheduleSendPolicy.parseDateTime("20261222", "2359", nowMillis, utc) is ScheduleSendPolicy.DateTimeParseResult.Valid)
    }

    @Test
    fun rejectsPastAndCurrentTimestamps() {
        // Past date
        assertTrue(ScheduleSendPolicy.parseDateTime("20261209", "2359", nowMillis, utc) is ScheduleSendPolicy.DateTimeParseResult.Invalid)
        // Exact current minute (17:30)
        assertTrue(ScheduleSendPolicy.parseDateTime("20261210", "1730", nowMillis, utc) is ScheduleSendPolicy.DateTimeParseResult.Invalid)
        // One minute in the future (17:31) is valid
        assertTrue(ScheduleSendPolicy.parseDateTime("20261210", "1731", nowMillis, utc) is ScheduleSendPolicy.DateTimeParseResult.Valid)
    }

    @Test
    fun enforces365DaySchedulingWindow() {
        // Exactly 365 days from 2026-12-10 17:30 UTC is 2027-12-10 17:30 UTC -> valid
        val withinLimit = ScheduleSendPolicy.parseDateTime("20271210", "1730", nowMillis, utc)
        assertTrue(withinLimit is ScheduleSendPolicy.DateTimeParseResult.Valid)

        // 365 days + 1 minute -> rejected
        val beyondLimit = ScheduleSendPolicy.parseDateTime("20271210", "1731", nowMillis, utc)
        assertTrue(beyondLimit is ScheduleSendPolicy.DateTimeParseResult.Invalid)
    }

    @Test
    fun handlesDstSpringForwardAndFallBackBoundaries() {
        val ny = TimeZone.getTimeZone("America/New_York")
        // 2026-03-08 01:00 EST (before spring-forward gap 02:00..02:59)
        val beforeSpringForward =
            Calendar.getInstance(ny).apply {
                clear()
                set(2026, Calendar.MARCH, 8, 1, 0, 0)
            }.timeInMillis

        // 02:30 does not exist in America/New_York on 2026-03-08 -> rejected
        val nonexistentGap = ScheduleSendPolicy.parseDateTime("20260308", "0230", beforeSpringForward, ny)
        assertTrue(nonexistentGap is ScheduleSendPolicy.DateTimeParseResult.Invalid)

        // 03:30 after spring-forward -> valid
        val afterSpringForward = ScheduleSendPolicy.parseDateTime("20260308", "0330", beforeSpringForward, ny)
        assertTrue(afterSpringForward is ScheduleSendPolicy.DateTimeParseResult.Valid)

        // 2026-11-01 00:30 EDT (before fall-back) -> 01:30 is valid
        val beforeFallBack =
            Calendar.getInstance(ny).apply {
                clear()
                set(2026, Calendar.NOVEMBER, 1, 0, 30, 0)
            }.timeInMillis
        val fallBack = ScheduleSendPolicy.parseDateTime("20261101", "0130", beforeFallBack, ny)
        assertTrue(fallBack is ScheduleSendPolicy.DateTimeParseResult.Valid)
    }

    @Test
    fun defaultDateTimeInputsPrefillsNextHourAndRollsOverMidnight() {
        assertEquals("20261210" to "1800", ScheduleSendPolicy.defaultDateTimeInputs(nowMillis, utc))

        val lateNight =
            Calendar.getInstance(utc).apply {
                clear()
                set(2026, Calendar.DECEMBER, 10, 23, 15, 0)
            }.timeInMillis
        assertEquals("20261211" to "0000", ScheduleSendPolicy.defaultDateTimeInputs(lateNight, utc))
    }

    @Test
    fun formatsLivePreviewForValidAndPartialInputs() {
        assertEquals(
            "Scheduled: Tue, Dec 22, 2026 · 08:30",
            ScheduleSendPolicy.formatPreview("20261222", "0830", utc, Locale.US),
        )
        assertEquals(
            "Scheduled: YYYY-MM-DD · 08:30",
            ScheduleSendPolicy.formatPreview("20260230", "0830", utc, Locale.US),
        )
        assertEquals(
            "Scheduled: Tue, Dec 22, 2026 · --:--",
            ScheduleSendPolicy.formatPreview("20261222", "08", utc, Locale.US),
        )
    }
}
