package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessGreetingLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessGreetingLabel.metaSuffix(false))
        assertNull(BusinessGreetingLabel.contentDescription(false))
        assertEquals(0, BusinessGreetingLabel.stateOf(false, 7))
        assertEquals(1, BusinessGreetingLabel.stateOf(true, 0))
        assertEquals(8, BusinessGreetingLabel.stateOf(true, 7))
        assertNull(BusinessGreetingLabel.inactivityMetaSuffix(0))
        assertNull(BusinessGreetingLabel.inactivityContentDescription(0))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business greeting",
            BusinessGreetingLabel.metaSuffix(true),
        )
        assertEquals(
            "business greeting",
            BusinessGreetingLabel.contentDescription(true),
        )
        assertEquals(
            " · greeting after 7d inactive",
            BusinessGreetingLabel.inactivityMetaSuffix(7),
        )
        assertEquals(
            "business greeting after 7 days inactive",
            BusinessGreetingLabel.inactivityContentDescription(7),
        )
    }
}
