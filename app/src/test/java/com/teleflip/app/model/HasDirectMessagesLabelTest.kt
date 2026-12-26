package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HasDirectMessagesLabelTest {
    @Test
    fun hasDirectMessagesShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 has direct messages",
            HasDirectMessagesLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has direct messages",
            HasDirectMessagesLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(HasDirectMessagesLabel.metaSuffix(false).resolveForTest())
        assertNull(HasDirectMessagesLabel.contentDescription(false).resolveForTest())
    }
}
