package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdministeredDirectMessagesLabelTest {
    @Test
    fun administeredGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 admin direct messages",
            AdministeredDirectMessagesLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "admin direct messages",
            AdministeredDirectMessagesLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(AdministeredDirectMessagesLabel.metaSuffix(false).resolveForTest())
        assertNull(AdministeredDirectMessagesLabel.contentDescription(false).resolveForTest())
    }
}
