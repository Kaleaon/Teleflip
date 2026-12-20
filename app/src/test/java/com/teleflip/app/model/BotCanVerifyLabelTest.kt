package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotCanVerifyLabelTest {
    @Test
    fun canVerifyShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can verify accounts", BotCanVerifyLabel.metaSuffix(true))
        assertEquals("bot can verify accounts", BotCanVerifyLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotCanVerifyLabel.metaSuffix(false))
        assertNull(BotCanVerifyLabel.contentDescription(false))
    }
}
