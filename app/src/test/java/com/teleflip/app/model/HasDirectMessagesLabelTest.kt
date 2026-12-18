package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HasDirectMessagesLabelTest {
    @Test
    fun hasDirectMessagesShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 has direct messages",
            HasDirectMessagesLabel.metaSuffix(true),
        )
        assertEquals(
            "has direct messages",
            HasDirectMessagesLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(HasDirectMessagesLabel.metaSuffix(false))
        assertNull(HasDirectMessagesLabel.contentDescription(false))
    }
}
