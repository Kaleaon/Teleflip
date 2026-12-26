package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGroupJoinLabelTest {
    @Test
    fun groupCapableBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can join groups", BotGroupJoinLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot can join groups", BotGroupJoinLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrDirectOnlyBotRendersNothing() {
        assertNull(BotGroupJoinLabel.metaSuffix(false).resolveForTest())
        assertNull(BotGroupJoinLabel.contentDescription(false).resolveForTest())
    }
}
