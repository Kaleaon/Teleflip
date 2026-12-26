package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotMenuCapableLabelTest {
    @Test
    fun menuCapableBotShowsSuffixAndSpokenHint() {
        assertEquals(" · can join attachment menu", BotMenuCapableLabel.metaSuffix(true).resolveForTest())
        assertEquals("can join attachment menu", BotMenuCapableLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotMenuCapableLabel.metaSuffix(false).resolveForTest())
        assertNull(BotMenuCapableLabel.contentDescription(false).resolveForTest())
    }
}
