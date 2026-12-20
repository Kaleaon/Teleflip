package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotManageBotsLabelTest {
    @Test
    fun managerBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can manage bots", BotManageBotsLabel.metaSuffix(true))
        assertEquals("bot can manage bots", BotManageBotsLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotManageBotsLabel.metaSuffix(false))
        assertNull(BotManageBotsLabel.contentDescription(false))
    }
}
