package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGroupAdminRightsLabelTest {
    @Test
    fun groupAdminRightsShowsSuffixAndSpokenHint() {
        assertEquals(" · bot requests group admin rights", BotGroupAdminRightsLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot requests group admin rights", BotGroupAdminRightsLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotGroupAdminRightsLabel.metaSuffix(false).resolveForTest())
        assertNull(BotGroupAdminRightsLabel.contentDescription(false).resolveForTest())
    }
}
