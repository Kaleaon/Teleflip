package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotBusinessConnectLabelTest {
    @Test
    fun businessBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can connect to business", BotBusinessConnectLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot can connect to business", BotBusinessConnectLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotBusinessConnectLabel.metaSuffix(false).resolveForTest())
        assertNull(BotBusinessConnectLabel.contentDescription(false).resolveForTest())
    }
}
