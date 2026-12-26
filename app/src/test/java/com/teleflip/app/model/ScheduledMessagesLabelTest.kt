package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduledMessagesLabelTest {
    @Test
    fun noScheduledMessagesRendersNothing() {
        assertNull(ScheduledMessagesLabel.metaSuffix(false).resolveForTest())
        assertNull(ScheduledMessagesLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun scheduledMessagesRenderSuffixAndSpokenForm() {
        assertEquals(" · scheduled", ScheduledMessagesLabel.metaSuffix(true).resolveForTest())
        assertEquals(
            "has scheduled messages",
            ScheduledMessagesLabel.contentDescription(true).resolveForTest(),
        )
    }
}
