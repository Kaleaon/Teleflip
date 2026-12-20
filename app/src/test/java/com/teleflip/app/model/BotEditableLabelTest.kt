package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotEditableLabelTest {
    @Test
    fun editableBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot you can edit", BotEditableLabel.metaSuffix(true))
        assertEquals("bot you can edit", BotEditableLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotEditableLabel.metaSuffix(false))
        assertNull(BotEditableLabel.contentDescription(false))
    }
}
