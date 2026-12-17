package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduledMessagesLabelTest {
    @Test
    fun noScheduledMessagesRendersNothing() {
        assertNull(ScheduledMessagesLabel.metaSuffix(false))
        assertNull(ScheduledMessagesLabel.contentDescription(false))
    }

    @Test
    fun scheduledMessagesRenderSuffixAndSpokenForm() {
        assertEquals(" · scheduled", ScheduledMessagesLabel.metaSuffix(true))
        assertEquals(
            "has scheduled messages",
            ScheduledMessagesLabel.contentDescription(true),
        )
    }
}
