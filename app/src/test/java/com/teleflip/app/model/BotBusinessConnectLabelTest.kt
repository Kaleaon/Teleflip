package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotBusinessConnectLabelTest {
    @Test
    fun businessBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can connect to business", BotBusinessConnectLabel.metaSuffix(true))
        assertEquals("bot can connect to business", BotBusinessConnectLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotBusinessConnectLabel.metaSuffix(false))
        assertNull(BotBusinessConnectLabel.contentDescription(false))
    }
}
