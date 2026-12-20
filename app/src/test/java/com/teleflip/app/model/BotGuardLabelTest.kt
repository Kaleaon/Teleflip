package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGuardLabelTest {
    @Test
    fun guardBotShowsSuffixAndSpokenHint() {
        assertEquals(" · guard bot", BotGuardLabel.metaSuffix(true))
        assertEquals("guard bot", BotGuardLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotGuardLabel.metaSuffix(false))
        assertNull(BotGuardLabel.contentDescription(false))
    }
}
