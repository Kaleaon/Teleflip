package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGroupAdminRightsLabelTest {
    @Test
    fun groupAdminRightsShowsSuffixAndSpokenHint() {
        assertEquals(" · bot requests group admin rights", BotGroupAdminRightsLabel.metaSuffix(true))
        assertEquals("bot requests group admin rights", BotGroupAdminRightsLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotGroupAdminRightsLabel.metaSuffix(false))
        assertNull(BotGroupAdminRightsLabel.contentDescription(false))
    }
}
