package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkedChatLabelTest {
    @Test
    fun linkedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 linked discussion",
            LinkedChatLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has a linked discussion chat",
            LinkedChatLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(LinkedChatLabel.metaSuffix(false).resolveForTest())
        assertNull(LinkedChatLabel.contentDescription(false).resolveForTest())
    }
}
