package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotMenuButtonLabelTest {
    @Test
    fun hasMenuButtonShowsSuffixAndSpokenHint() {
        assertEquals(" · bot has menu button", BotMenuButtonLabel.metaSuffix(true))
        assertEquals("bot has menu button", BotMenuButtonLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotMenuButtonLabel.metaSuffix(false))
        assertNull(BotMenuButtonLabel.contentDescription(false))
    }
}
