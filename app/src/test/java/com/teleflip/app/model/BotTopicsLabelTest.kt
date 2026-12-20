package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotTopicsLabelTest {
    @Test
    fun threadedBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot has topics", BotTopicsLabel.metaSuffix(true))
        assertEquals("bot has topics", BotTopicsLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotTopicsLabel.metaSuffix(false))
        assertNull(BotTopicsLabel.contentDescription(false))
    }
}
