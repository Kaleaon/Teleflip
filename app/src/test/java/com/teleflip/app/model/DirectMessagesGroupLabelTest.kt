package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectMessagesGroupLabelTest {
    @Test
    fun directMessagesGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 direct messages group",
            DirectMessagesGroupLabel.metaSuffix(true),
        )
        assertEquals(
            "direct messages group",
            DirectMessagesGroupLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(DirectMessagesGroupLabel.metaSuffix(false))
        assertNull(DirectMessagesGroupLabel.contentDescription(false))
    }
}
