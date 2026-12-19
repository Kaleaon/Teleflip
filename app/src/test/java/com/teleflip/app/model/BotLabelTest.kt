package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotLabelTest {
    @Test
    fun botChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " · bot",
            BotLabel.metaSuffix(isBot = true),
        )
        assertEquals(
            "bot",
            BotLabel.contentDescription(isBot = true),
        )
    }

    @Test
    fun humanChatStaysSilent() {
        assertNull(BotLabel.metaSuffix(isBot = false))
        assertNull(BotLabel.contentDescription(isBot = false))
    }
}
