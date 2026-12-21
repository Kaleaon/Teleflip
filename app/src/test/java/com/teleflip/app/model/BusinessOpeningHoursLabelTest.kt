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
    }

    @Test
    fun packedStateRoundTripsIntervalCount() {
        assertEquals(0, BusinessOpeningHoursLabel.stateOf(false, 7))
        assertEquals(1, BusinessOpeningHoursLabel.stateOf(true, 0))
        assertEquals(1, BusinessOpeningHoursLabel.stateOf(true, -2))
        assertEquals(8, BusinessOpeningHoursLabel.stateOf(true, 7))
        assertEquals(0, BusinessOpeningHoursLabel.intervalCountOf(0))
        assertEquals(0, BusinessOpeningHoursLabel.intervalCountOf(1))
        assertEquals(7, BusinessOpeningHoursLabel.intervalCountOf(8))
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
