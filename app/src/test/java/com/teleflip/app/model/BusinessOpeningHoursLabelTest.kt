package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessOpeningHoursLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessOpeningHoursLabel.metaSuffix(false))
        assertNull(BusinessOpeningHoursLabel.contentDescription(false))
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
