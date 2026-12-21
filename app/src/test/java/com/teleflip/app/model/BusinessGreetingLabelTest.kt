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
        assertEquals(232, BusinessGreetingLabel.stateOf(true, 7))
        assertEquals(235, BusinessGreetingLabel.stateOf(true, 7, 3))
        assertEquals(7, BusinessGreetingLabel.inactivityDaysOf(235))
        assertEquals(3, BusinessGreetingLabel.recipientsCodeOfState(235))
        assertEquals(0, BusinessGreetingLabel.inactivityDaysOf(0))
        assertEquals(0, BusinessGreetingLabel.recipientsCodeOfState(0))
        assertNull(BusinessGreetingLabel.inactivityMetaSuffix(0))
        assertNull(BusinessGreetingLabel.inactivityContentDescription(0))
        assertNull(BusinessGreetingLabel.recipientsContentDescription(0))
        assertNull(BusinessGreetingLabel.recipientsContentDescription(33))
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
        val newChats = BusinessGreetingLabel.recipientsCodeOf(false, true, false, false, false)
        assertEquals(3, newChats)
        assertEquals("greeting for new chats", BusinessGreetingLabel.recipientsContentDescription(newChats))
        val excluded = BusinessGreetingLabel.recipientsCodeOf(false, false, true, false, true)
        assertEquals("greeting except contacts", BusinessGreetingLabel.recipientsContentDescription(excluded))
        assertEquals("greeting for selected chats", BusinessGreetingLabel.recipientsContentDescription(1))
    }
}
