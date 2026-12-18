package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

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
}
