package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class DateDividerPolicyTest {
    private val zone: ZoneId = ZoneId.of("America/Chicago")
    private val today: LocalDate = LocalDate.of(2026, 12, 18)

    private fun epochSeconds(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 12,
    ): Int =
        ZonedDateTime
            .of(year, month, day, hour, 0, 0, 0, zone)
            .toEpochSecond()
            .toInt()

    @Test
    fun firstMessageShowsItsDay() {
        assertEquals(
            "Today",
            DateDividerPolicy.dividerLabel(0, epochSeconds(2026, 12, 18, 9), today, zone),
        )
        assertEquals(
            "Yesterday",
            DateDividerPolicy.dividerLabel(0, epochSeconds(2026, 12, 17, 23), today, zone),
        )
    }

    @Test
    fun sameDayHasNoDivider() {
        assertNull(
            DateDividerPolicy.dividerLabel(
                epochSeconds(2026, 12, 18, 1),
                epochSeconds(2026, 12, 18, 23),
                today,
                zone,
            ),
        )
    }

    @Test
    fun dayChangeShowsNewDay() {
        assertEquals(
            "Today",
            DateDividerPolicy.dividerLabel(
                epochSeconds(2026, 12, 17, 23),
                epochSeconds(2026, 12, 18, 0),
                today,
                zone,
            ),
        )
        assertEquals(
            "Wed, Dec 16",
            DateDividerPolicy.dividerLabel(
                epochSeconds(2026, 12, 15),
                epochSeconds(2026, 12, 16),
                today,
                zone,
            ),
        )
    }

    @Test
    fun olderYearShowsYear() {
        assertEquals(
            "Jun 1, 2025",
            DateDividerPolicy.dividerLabel(0, epochSeconds(2025, 6, 1), today, zone),
        )
    }

    @Test
    fun unknownDatesGetNoDivider() {
        assertNull(DateDividerPolicy.dividerLabel(0, 0, today, zone))
        assertNull(
            DateDividerPolicy.dividerLabel(epochSeconds(2026, 12, 18), 0, today, zone),
        )
    }

    @Test
    fun sameTimestampAndMidnightRolloverHandledAccurately() {
        val t = epochSeconds(2026, 12, 18, 23)
        assertNull(DateDividerPolicy.dividerLabel(t, t, today, zone))

        val beforeMidnight = ZonedDateTime.of(2026, 12, 18, 23, 59, 59, 0, zone).toEpochSecond().toInt()
        val atMidnight = ZonedDateTime.of(2026, 12, 19, 0, 0, 0, 0, zone).toEpochSecond().toInt()
        val nextDay = LocalDate.of(2026, 12, 19)
        assertEquals("Today", DateDividerPolicy.dividerLabel(beforeMidnight, atMidnight, nextDay, zone))
    }

    @Test
    fun dstTransitionsPreserveCalendarDayBoundaries() {
        // America/Chicago spring-forward: 2026-03-08 (23-hour day)
        val springMorning = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, zone).toEpochSecond().toInt()
        val springLate = ZonedDateTime.of(2026, 3, 8, 23, 30, 0, 0, zone).toEpochSecond().toInt()
        val springNext = ZonedDateTime.of(2026, 3, 9, 0, 5, 0, 0, zone).toEpochSecond().toInt()
        val refSpring = LocalDate.of(2026, 3, 9)
        assertNull(DateDividerPolicy.dividerLabel(springMorning, springLate, refSpring, zone))
        assertEquals("Today", DateDividerPolicy.dividerLabel(springLate, springNext, refSpring, zone))

        // America/Chicago fall-back: 2026-11-01 (25-hour day)
        val fallEarly = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, zone).toEpochSecond().toInt()
        val fallLate = ZonedDateTime.of(2026, 11, 1, 23, 30, 0, 0, zone).toEpochSecond().toInt()
        val fallNext = ZonedDateTime.of(2026, 11, 2, 0, 5, 0, 0, zone).toEpochSecond().toInt()
        val refFall = LocalDate.of(2026, 11, 2)
        assertNull(DateDividerPolicy.dividerLabel(fallEarly, fallLate, refFall, zone))
        assertEquals("Today", DateDividerPolicy.dividerLabel(fallLate, fallNext, refFall, zone))
    }

    @Test
    fun timezoneShiftChangesDividerDayForSameInstant() {
        // 2026-12-18T22:00:00Z is Dec 18 in America/Chicago (UTC-6) and Dec 19 in Asia/Tokyo (UTC+9).
        val utcInstant = ZonedDateTime.of(2026, 12, 18, 22, 0, 0, 0, ZoneId.of("UTC")).toEpochSecond().toInt()
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals(
            "Today",
            DateDividerPolicy.dividerLabel(0, utcInstant, LocalDate.of(2026, 12, 18), zone),
        )
        assertEquals(
            "Today",
            DateDividerPolicy.dividerLabel(0, utcInstant, LocalDate.of(2026, 12, 19), tokyo),
        )
        assertEquals(
            "Yesterday",
            DateDividerPolicy.dividerLabel(0, utcInstant, LocalDate.of(2026, 12, 20), tokyo),
        )
    }

    @Test
    fun localeChangeUpdatesFormattingAndReusesCachedFormatters() {
        val dec16 = epochSeconds(2026, 12, 16)
        val usLabel = DateDividerPolicy.dividerLabel(0, dec16, today, zone, Locale.US)
        val frLabel = DateDividerPolicy.dividerLabel(0, dec16, today, zone, Locale.FRANCE)
        assertEquals("Wed, Dec 16", usLabel)
        assertEquals(
            LocalDate.of(2026, 12, 16).format(DateDividerPolicy.formatterFor(sameYear = true, locale = Locale.FRANCE)),
            frLabel,
        )
        assertSame(
            DateDividerPolicy.formatterFor(sameYear = true, locale = Locale.US),
            DateDividerPolicy.formatterFor(sameYear = true, locale = Locale.US),
        )
        assertNotSame(
            DateDividerPolicy.formatterFor(sameYear = true, locale = Locale.US),
            DateDividerPolicy.formatterFor(sameYear = true, locale = Locale.FRANCE),
        )
        assertNotSame(
            DateDividerPolicy.formatterFor(sameYear = true, locale = Locale.US),
            DateDividerPolicy.formatterFor(sameYear = false, locale = Locale.US),
        )
    }
}
