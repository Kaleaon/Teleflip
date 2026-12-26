package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotMenuButtonLabelTest {
    @Test
    fun hasMenuButtonShowsSuffixAndSpokenHint() {
        assertEquals(" · bot has menu button", BotMenuButtonLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot has menu button", BotMenuButtonLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotMenuButtonLabel.metaSuffix(false).resolveForTest())
        assertNull(BotMenuButtonLabel.contentDescription(false).resolveForTest())
    }
}
