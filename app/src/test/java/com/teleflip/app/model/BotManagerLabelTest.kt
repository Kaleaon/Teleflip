package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotManagerLabelTest {
    @Test
    fun managedBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot has manager bot", BotManagerLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot has manager bot", BotManagerLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrStandaloneBotRendersNothing() {
        assertNull(BotManagerLabel.metaSuffix(false).resolveForTest())
        assertNull(BotManagerLabel.contentDescription(false).resolveForTest())
    }
}
