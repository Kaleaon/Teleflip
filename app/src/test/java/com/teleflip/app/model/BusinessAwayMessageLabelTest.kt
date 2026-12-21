package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessAwayMessageLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessAwayMessageLabel.metaSuffix(false))
        assertNull(BusinessAwayMessageLabel.contentDescription(false))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, false))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, true))
        assertEquals(1, BusinessAwayMessageLabel.stateOf(true, false))
        assertEquals(2, BusinessAwayMessageLabel.stateOf(true, true))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, true, 2))
        assertEquals(1, BusinessAwayMessageLabel.stateOf(true, false, 9))
        assertEquals(3, BusinessAwayMessageLabel.stateOf(true, false, 1))
        assertEquals(4, BusinessAwayMessageLabel.stateOf(true, false, 2))
        assertEquals(5, BusinessAwayMessageLabel.stateOf(true, false, 3))
        assertEquals(6, BusinessAwayMessageLabel.stateOf(true, true, 1))
        assertEquals(7, BusinessAwayMessageLabel.stateOf(true, true, 2))
        assertEquals(8, BusinessAwayMessageLabel.stateOf(true, true, 3))
        assertEquals(listOf(0, 0, 0, 1, 2, 3, 1, 2, 3, 0), (0..9).map { BusinessAwayMessageLabel.scheduleCodeOf(it) })
        assertNull(BusinessAwayMessageLabel.offlineOnlyMetaSuffix(false))
        assertNull(BusinessAwayMessageLabel.recipientsContentDescription(33))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, true, 2, 3))
        assertEquals(0, BusinessAwayMessageLabel.recipientsCodeOfState(7))
        assertNull(BusinessAwayMessageLabel.scheduleMetaSuffix(0))
        assertNull(BusinessAwayMessageLabel.scheduleContentDescription(9))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business away message",
            BusinessAwayMessageLabel.metaSuffix(true),
        )
        assertEquals(
            "business away message",
            BusinessAwayMessageLabel.contentDescription(true),
        )
        assertEquals(
            " \u00b7 away message offline only",
            BusinessAwayMessageLabel.offlineOnlyMetaSuffix(true),
        )
        assertEquals(" · away message always on", BusinessAwayMessageLabel.scheduleMetaSuffix(1))
        assertEquals(" · away message outside business hours", BusinessAwayMessageLabel.scheduleMetaSuffix(2))
        assertEquals(" · away message on custom schedule", BusinessAwayMessageLabel.scheduleMetaSuffix(3))
        assertEquals("away message always on", BusinessAwayMessageLabel.scheduleContentDescription(1))
        assertEquals("away message outside business hours", BusinessAwayMessageLabel.scheduleContentDescription(2))
        assertEquals("away message on custom schedule", BusinessAwayMessageLabel.scheduleContentDescription(3))
        // Slice 502: new-chats recipients pack above the base.
        val newChats = BusinessAwayMessageLabel.recipientsCodeOf(false, true, false, false, false)
        assertEquals(3, newChats)
        assertEquals(34, BusinessAwayMessageLabel.stateOf(true, true, 2, newChats))
        assertEquals(2, BusinessAwayMessageLabel.scheduleCodeOf(34))
        assertEquals(3, BusinessAwayMessageLabel.recipientsCodeOfState(34))
        assertEquals("away message for new chats", BusinessAwayMessageLabel.recipientsContentDescription(newChats))
        val excluded = BusinessAwayMessageLabel.recipientsCodeOf(false, false, true, false, true)
        assertEquals("away message except contacts", BusinessAwayMessageLabel.recipientsContentDescription(excluded))
        assertEquals("away message for selected chats", BusinessAwayMessageLabel.recipientsContentDescription(1))
    }
}
