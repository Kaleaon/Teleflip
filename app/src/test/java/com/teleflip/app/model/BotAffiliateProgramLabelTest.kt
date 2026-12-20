package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotAffiliateProgramLabelTest {
    @Test
    fun hasAffiliateProgramShowsSuffixAndSpokenHint() {
        assertEquals(" · bot has affiliate program", BotAffiliateProgramLabel.metaSuffix(true))
        assertEquals("bot has affiliate program", BotAffiliateProgramLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotAffiliateProgramLabel.metaSuffix(false))
        assertNull(BotAffiliateProgramLabel.contentDescription(false))
    }
}
