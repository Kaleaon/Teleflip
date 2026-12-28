package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessAwayMessageLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessAwayMessageLabel.contentDescription(false).resolveForTest())
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, false))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, true))
        assertEquals(1, BusinessAwayMessageLabel.stateOf(true, false))
        assertEquals(1002, BusinessAwayMessageLabel.stateOf(true, true))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, true, 2))
        assertEquals(1, BusinessAwayMessageLabel.stateOf(true, false, 9))
        assertEquals(2003, BusinessAwayMessageLabel.stateOf(true, false, 1))
        assertEquals(3004, BusinessAwayMessageLabel.stateOf(true, false, 2))
        assertEquals(4005, BusinessAwayMessageLabel.stateOf(true, false, 3))
        assertEquals(5006, BusinessAwayMessageLabel.stateOf(true, true, 1))
        assertEquals(6007, BusinessAwayMessageLabel.stateOf(true, true, 2))
        assertEquals(7008, BusinessAwayMessageLabel.stateOf(true, true, 3))
        assertEquals(
            listOf(0, 0, 0, 1, 2, 3, 1, 2, 3),
            listOf(0, 1, 1002, 2003, 3004, 4005, 5006, 6007, 7008).map { BusinessAwayMessageLabel.scheduleCodeOf(it) },
        )
        assertNull(BusinessAwayMessageLabel.namedChatsContentDescription(0).resolveForTest())
        assertNull(BusinessAwayMessageLabel.customWindowContentDescription(0).resolveForTest())
        // Slice 507: a window on a non-custom schedule is dropped.
        assertEquals(30036, BusinessAwayMessageLabel.stateOf(true, true, 2, 3, 5, 14))
        assertNull(BusinessAwayMessageLabel.offlineOnlyMetaSuffix(false).resolveForTest())
        assertNull(BusinessAwayMessageLabel.recipientsContentDescription(33).resolveForTest())
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, true, 2, 3))
        assertEquals(0, BusinessAwayMessageLabel.recipientsCodeOfState(7))
        assertNull(BusinessAwayMessageLabel.scheduleContentDescription(0).resolveForTest())
        assertNull(BusinessAwayMessageLabel.scheduleContentDescription(9).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            "business away message",
            BusinessAwayMessageLabel.contentDescription(true).resolveForTest(),
        )
        assertEquals(
            " \u00b7 away message offline only",
            BusinessAwayMessageLabel.offlineOnlyMetaSuffix(true).resolveForTest(),
        )
        assertEquals("away message always on", BusinessAwayMessageLabel.scheduleContentDescription(1).resolveForTest())
        assertEquals("away message outside business hours", BusinessAwayMessageLabel.scheduleContentDescription(2).resolveForTest())
        assertEquals("away message on custom schedule", BusinessAwayMessageLabel.scheduleContentDescription(3).resolveForTest())
        // Slice 502: new-chats recipients pack above the base.
        val newChats = BusinessAwayMessageLabel.recipientsCodeOf(false, true, false, false, false)
        assertEquals(3, newChats)
        assertEquals(30031, BusinessAwayMessageLabel.stateOf(true, true, 2, newChats))
        assertEquals(2, BusinessAwayMessageLabel.scheduleCodeOf(30031))
        assertEquals(3, BusinessAwayMessageLabel.recipientsCodeOfState(30031))
        // Slice 506: named-chat count packs below the base/recipients core.
        assertEquals(30036, BusinessAwayMessageLabel.stateOf(true, true, 2, newChats, 5))
        assertEquals(2, BusinessAwayMessageLabel.scheduleCodeOf(30036))
        assertEquals(3, BusinessAwayMessageLabel.recipientsCodeOfState(30036))
        assertEquals("away message names 1 specific chat", BusinessAwayMessageLabel.namedChatsContentDescription(1).resolveForTest())
        assertEquals("away message names 5 specific chats", BusinessAwayMessageLabel.namedChatsContentDescription(5).resolveForTest())
        assertEquals("away message names 1000+ specific chats", BusinessAwayMessageLabel.namedChatsContentDescription(1000).resolveForTest())
        // Slice 507: custom-window days pack above the core.
        assertEquals(3730733, BusinessAwayMessageLabel.stateOf(true, true, 3, newChats, 5, 14))
        assertEquals(3, BusinessAwayMessageLabel.scheduleCodeOf(3730733))
        assertEquals(3, BusinessAwayMessageLabel.recipientsCodeOfState(3730733))
        assertEquals("away message custom window 1 day", BusinessAwayMessageLabel.customWindowContentDescription(1).resolveForTest())
        assertEquals("away message custom window 14 days", BusinessAwayMessageLabel.customWindowContentDescription(14).resolveForTest())
        assertEquals("away message custom window 1000+ days", BusinessAwayMessageLabel.customWindowContentDescription(1000).resolveForTest())
        assertEquals("away message for new chats", BusinessAwayMessageLabel.recipientsContentDescription(newChats).resolveForTest())
        val excluded = BusinessAwayMessageLabel.recipientsCodeOf(false, false, true, false, true)
        assertEquals("away message except contacts", BusinessAwayMessageLabel.recipientsContentDescription(excluded).resolveForTest())
        assertEquals("away message for selected chats", BusinessAwayMessageLabel.recipientsContentDescription(1).resolveForTest())
    }
}
