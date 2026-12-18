package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtherMessagesOffLabelTest {
    @Test
    fun otherMessagesOffAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no stickers/GIFs",
            OtherMessagesOffLabel.metaSuffix(true),
        )
        assertEquals(
            "you cannot send animations, games, stickers or dice " +
                "or use inline bots in this group",
            OtherMessagesOffLabel.contentDescription(true),
        )
    }

    @Test
    fun otherMessagesAllowedRendersNothing() {
        assertNull(OtherMessagesOffLabel.metaSuffix(false))
        assertNull(OtherMessagesOffLabel.contentDescription(false))
    }
}
