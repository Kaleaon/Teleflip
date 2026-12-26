package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotEditableLabelTest {
    @Test
    fun editableBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot you can edit", BotEditableLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot you can edit", BotEditableLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotEditableLabel.metaSuffix(false).resolveForTest())
        assertNull(BotEditableLabel.contentDescription(false).resolveForTest())
    }
}
