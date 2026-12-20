package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGroupJoinLabelTest {
    @Test
    fun groupCapableBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can join groups", BotGroupJoinLabel.metaSuffix(true))
        assertEquals("bot can join groups", BotGroupJoinLabel.contentDescription(true))
    }

    @Test
    fun unknownOrDirectOnlyBotRendersNothing() {
        assertNull(BotGroupJoinLabel.metaSuffix(false))
        assertNull(BotGroupJoinLabel.contentDescription(false))
    }
}
