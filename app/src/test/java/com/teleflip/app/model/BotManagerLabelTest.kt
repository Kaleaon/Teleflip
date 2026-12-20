package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotManagerLabelTest {
    @Test
    fun managedBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot has manager bot", BotManagerLabel.metaSuffix(true))
        assertEquals("bot has manager bot", BotManagerLabel.contentDescription(true))
    }

    @Test
    fun unknownOrStandaloneBotRendersNothing() {
        assertNull(BotManagerLabel.metaSuffix(false))
        assertNull(BotManagerLabel.contentDescription(false))
    }
}
