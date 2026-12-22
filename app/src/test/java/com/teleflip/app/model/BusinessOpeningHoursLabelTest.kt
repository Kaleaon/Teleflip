package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessOpeningHoursLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessOpeningHoursLabel.metaSuffix(false))
        assertNull(BusinessOpeningHoursLabel.intervalContentDescription(0))
        assertNull(BusinessOpeningHoursLabel.intervalContentDescription(-1))
        assertNull(BusinessOpeningHoursLabel.daysContentDescription(8))
        assertNull(BusinessOpeningHoursLabel.weeklyContentDescription(0))
        assertNull(BusinessOpeningHoursLabel.weeklyContentDescription(673))
        assertNull(BusinessOpeningHoursLabel.timeZoneMetaSuffix(""))
        assertNull(BusinessOpeningHoursLabel.timeZoneMetaSuffix("  "))
        assertEquals("", normalizeBusinessTimeZoneId(null))
    }

    @Test
    fun packedStateRoundTripsIntervalCount() {
        assertEquals(0, BusinessOpeningHoursLabel.stateOf(false, 7, 5))
        assertEquals(1, BusinessOpeningHoursLabel.stateOf(true, 0))
        assertEquals(1, BusinessOpeningHoursLabel.stateOf(true, -2, -1))
        assertEquals(62, BusinessOpeningHoursLabel.stateOf(true, 7, 5))
        assertEquals(0, BusinessOpeningHoursLabel.intervalCountOf(0))
        assertEquals(0, BusinessOpeningHoursLabel.intervalCountOf(1))
        assertEquals(7, BusinessOpeningHoursLabel.intervalCountOf(62))
        assertEquals(0, BusinessOpeningHoursLabel.daysCoveredOf(emptyList()))
        assertEquals(1, BusinessOpeningHoursLabel.daysCoveredOf(listOf(540 to 1020, 1080 to 1200)))
        assertEquals(2, BusinessOpeningHoursLabel.daysCoveredOf(listOf(1380 to 1500)))
        assertEquals(7, BusinessOpeningHoursLabel.daysCoveredOf(listOf(0 to 10080)))
        assertEquals(2, BusinessOpeningHoursLabel.daysCoveredOf(listOf(10020 to 10140)))
        assertEquals(129601358, BusinessOpeningHoursLabel.stateOf(true, 7, 5, 162))
        assertEquals(7, BusinessOpeningHoursLabel.intervalCountOf(129601358))
        assertEquals(0, BusinessOpeningHoursLabel.weeklyQuarterHoursOf(62))
        assertEquals(162, BusinessOpeningHoursLabel.weeklyQuarterHoursOf(129601358))
        assertEquals(0, BusinessOpeningHoursLabel.weeklyQuarterHoursOf(emptyList()))
        assertEquals(32, BusinessOpeningHoursLabel.weeklyQuarterHoursOf(listOf(540 to 1020)))
        assertEquals(672, BusinessOpeningHoursLabel.weeklyQuarterHoursOf(listOf(0 to 10080, 0 to 10080)))
    }

    @Test
    fun intervalCountRendersSuffixAndSpokenForm() {
        assertEquals(
            "business hours in 1 weekly interval",
            BusinessOpeningHoursLabel.intervalContentDescription(1),
        )
        assertEquals(
            "business hours in 7 weekly intervals",
            BusinessOpeningHoursLabel.intervalContentDescription(7),
        )
        assertEquals("business hours on 1 day a week", BusinessOpeningHoursLabel.daysContentDescription(1))
        assertEquals("business hours on 5 days a week", BusinessOpeningHoursLabel.daysContentDescription(5))
        assertEquals("business hours every day", BusinessOpeningHoursLabel.daysContentDescription(7))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(" · business hours", BusinessOpeningHoursLabel.metaSuffix(true))
        assertEquals("open 45 minutes a week", BusinessOpeningHoursLabel.weeklyContentDescription(3))
        assertEquals("open 1 hour a week", BusinessOpeningHoursLabel.weeklyContentDescription(4))
        assertEquals("open 1 hour 30 minutes a week", BusinessOpeningHoursLabel.weeklyContentDescription(6))
        assertEquals("open 40 hours 30 minutes a week", BusinessOpeningHoursLabel.weeklyContentDescription(162))
        assertEquals("open 168 hours a week", BusinessOpeningHoursLabel.weeklyContentDescription(672))
        assertEquals("America/Chicago", normalizeBusinessTimeZoneId("  America/Chicago "))
        assertEquals(
            " \u00b7 business hours time zone: America/Chicago",
            BusinessOpeningHoursLabel.timeZoneMetaSuffix("America/Chicago"),
        )
    }
}
