package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotChannelAdminRightsLabelTest {
    @Test
    fun channelAdminRightsShowsSuffixAndSpokenHint() {
        assertEquals(" · bot requests channel admin rights", BotChannelAdminRightsLabel.metaSuffix(true))
        assertEquals("bot requests channel admin rights", BotChannelAdminRightsLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotChannelAdminRightsLabel.metaSuffix(false))
        assertNull(BotChannelAdminRightsLabel.contentDescription(false))
    }
}
