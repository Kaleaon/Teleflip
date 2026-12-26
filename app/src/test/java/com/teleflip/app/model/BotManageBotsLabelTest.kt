package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotManageBotsLabelTest {
    @Test
    fun managerBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can manage bots", BotManageBotsLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot can manage bots", BotManageBotsLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotManageBotsLabel.metaSuffix(false).resolveForTest())
        assertNull(BotManageBotsLabel.contentDescription(false).resolveForTest())
    }
}
