package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotAffiliateProgramLabelTest {
    @Test
    fun hasAffiliateProgramShowsSuffixAndSpokenHint() {
        assertEquals(" · bot has affiliate program", BotAffiliateProgramLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot has affiliate program", BotAffiliateProgramLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotAffiliateProgramLabel.metaSuffix(false).resolveForTest())
        assertNull(BotAffiliateProgramLabel.contentDescription(false).resolveForTest())
    }
}
