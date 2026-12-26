package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGuestQueriesLabelTest {
    @Test
    fun guestQueriesBotShowsSuffixAndSpokenHint() {
        assertEquals(" · guest queries", BotGuestQueriesLabel.metaSuffix(true).resolveForTest())
        assertEquals("guest queries", BotGuestQueriesLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotGuestQueriesLabel.metaSuffix(false).resolveForTest())
        assertNull(BotGuestQueriesLabel.contentDescription(false).resolveForTest())
    }
}
