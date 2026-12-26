package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotCanVerifyLabelTest {
    @Test
    fun canVerifyShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can verify accounts", BotCanVerifyLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot can verify accounts", BotCanVerifyLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotCanVerifyLabel.metaSuffix(false).resolveForTest())
        assertNull(BotCanVerifyLabel.contentDescription(false).resolveForTest())
    }
}
