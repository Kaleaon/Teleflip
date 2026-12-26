package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotLabelTest {
    @Test
    fun botChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " · bot",
            BotLabel.metaSuffix(isBot = true).resolveForTest(),
        )
        assertEquals(
            "bot",
            BotLabel.contentDescription(isBot = true).resolveForTest(),
        )
    }

    @Test
    fun humanChatStaysSilent() {
        assertNull(BotLabel.metaSuffix(isBot = false).resolveForTest())
        assertNull(BotLabel.contentDescription(isBot = false).resolveForTest())
    }
}
