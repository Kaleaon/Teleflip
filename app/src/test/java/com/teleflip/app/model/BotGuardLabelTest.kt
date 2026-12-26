package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGuardLabelTest {
    @Test
    fun guardBotShowsSuffixAndSpokenHint() {
        assertEquals(" · guard bot", BotGuardLabel.metaSuffix(true).resolveForTest())
        assertEquals("guard bot", BotGuardLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotGuardLabel.metaSuffix(false).resolveForTest())
        assertNull(BotGuardLabel.contentDescription(false).resolveForTest())
    }
}
