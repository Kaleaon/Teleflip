package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkedChatLabelTest {
    @Test
    fun linkedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 linked discussion",
            LinkedChatLabel.metaSuffix(true),
        )
        assertEquals(
            "has a linked discussion chat",
            LinkedChatLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(LinkedChatLabel.metaSuffix(false))
        assertNull(LinkedChatLabel.contentDescription(false))
    }
}
