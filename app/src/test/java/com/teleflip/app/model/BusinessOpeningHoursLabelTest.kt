package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessOpeningHoursLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessOpeningHoursLabel.metaSuffix(false))
        assertNull(BusinessOpeningHoursLabel.contentDescription(false))
        assertNull(BusinessOpeningHoursLabel.intervalMetaSuffix(0))
        assertNull(BusinessOpeningHoursLabel.intervalContentDescription(0))
        assertNull(BusinessOpeningHoursLabel.intervalMetaSuffix(-1))
        assertNull(BusinessOpeningHoursLabel.daysMetaSuffix(0))
        assertNull(BusinessOpeningHoursLabel.daysContentDescription(8))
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
        assertEquals(0, BusinessOpeningHoursLabel.daysCoveredOf(0))
        assertEquals(5, BusinessOpeningHoursLabel.daysCoveredOf(62))
        assertEquals(0, BusinessOpeningHoursLabel.daysCoveredOf(emptyList()))
        assertEquals(1, BusinessOpeningHoursLabel.daysCoveredOf(listOf(540 to 1020, 1080 to 1200)))
        assertEquals(2, BusinessOpeningHoursLabel.daysCoveredOf(listOf(1380 to 1500)))
        assertEquals(7, BusinessOpeningHoursLabel.daysCoveredOf(listOf(0 to 10080)))
        assertEquals(2, BusinessOpeningHoursLabel.daysCoveredOf(listOf(10020 to 10140)))
    }

    @Test
    fun intervalCountRendersSuffixAndSpokenForm() {
        assertEquals(
            " \u00b7 business hours in 1 weekly interval",
            BusinessOpeningHoursLabel.intervalMetaSuffix(1),
        )
        assertEquals(
            "business hours in 7 weekly intervals",
            BusinessOpeningHoursLabel.intervalContentDescription(7),
        )
        assertEquals(" \u00b7 business hours on 1 day a week", BusinessOpeningHoursLabel.daysMetaSuffix(1))
        assertEquals("business hours on 5 days a week", BusinessOpeningHoursLabel.daysContentDescription(5))
        assertEquals("business hours every day", BusinessOpeningHoursLabel.daysContentDescription(7))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business hours",
            BusinessOpeningHoursLabel.metaSuffix(true),
        )
        assertEquals(
            "business hours",
            BusinessOpeningHoursLabel.contentDescription(true),
        )
    }
}
