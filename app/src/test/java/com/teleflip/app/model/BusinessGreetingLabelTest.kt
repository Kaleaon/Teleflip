package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessGreetingLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessGreetingLabel.metaSuffix(false).resolveForTest())
        assertNull(BusinessGreetingLabel.contentDescription(false).resolveForTest())
        assertEquals(0, BusinessGreetingLabel.stateOf(false, 7))
        assertEquals(1, BusinessGreetingLabel.stateOf(true, 0))
        assertEquals(231232, BusinessGreetingLabel.stateOf(true, 7))
        assertEquals(234235, BusinessGreetingLabel.stateOf(true, 7, 3))
        assertEquals(234239, BusinessGreetingLabel.stateOf(true, 7, 3, 4))
        assertEquals(7, BusinessGreetingLabel.inactivityDaysOf(234239))
        assertEquals(3, BusinessGreetingLabel.recipientsCodeOfState(234239))
        assertEquals(0, BusinessGreetingLabel.inactivityDaysOf(0))
        assertEquals(0, BusinessGreetingLabel.recipientsCodeOfState(0))
        assertNull(BusinessGreetingLabel.namedChatsContentDescription(0).resolveForTest())
        assertNull(BusinessGreetingLabel.inactivityMetaSuffix(0).resolveForTest())
        assertNull(BusinessGreetingLabel.inactivityContentDescription(0).resolveForTest())
        assertNull(BusinessGreetingLabel.recipientsContentDescription(0).resolveForTest())
        assertNull(BusinessGreetingLabel.recipientsContentDescription(33).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business greeting",
            BusinessGreetingLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "business greeting",
            BusinessGreetingLabel.contentDescription(true).resolveForTest(),
        )
        assertEquals(
            " · greeting after 7d inactive",
            BusinessGreetingLabel.inactivityMetaSuffix(7).resolveForTest(),
        )
        assertEquals(
            "business greeting after 7 days inactive",
            BusinessGreetingLabel.inactivityContentDescription(7).resolveForTest(),
        )
        val newChats = BusinessGreetingLabel.recipientsCodeOf(false, true, false, false, false)
        assertEquals(3, newChats)
        assertEquals("greeting for new chats", BusinessGreetingLabel.recipientsContentDescription(newChats).resolveForTest())
        val excluded = BusinessGreetingLabel.recipientsCodeOf(false, false, true, false, true)
        assertEquals("greeting except contacts", BusinessGreetingLabel.recipientsContentDescription(excluded).resolveForTest())
        assertEquals("greeting for selected chats", BusinessGreetingLabel.recipientsContentDescription(1).resolveForTest())
        assertEquals("business greeting names 1 specific chat", BusinessGreetingLabel.namedChatsContentDescription(1).resolveForTest())
        assertEquals("business greeting names 4 specific chats", BusinessGreetingLabel.namedChatsContentDescription(4).resolveForTest())
        assertEquals("business greeting names 1000+ specific chats", BusinessGreetingLabel.namedChatsContentDescription(1000).resolveForTest())
    }
}
