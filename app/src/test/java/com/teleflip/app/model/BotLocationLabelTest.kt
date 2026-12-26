package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotLocationLabelTest {
    @Test
    fun locationBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot may ask for location", BotLocationLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot may ask for location", BotLocationLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrNoLocationBotRendersNothing() {
        assertNull(BotLocationLabel.metaSuffix(false).resolveForTest())
        assertNull(BotLocationLabel.contentDescription(false).resolveForTest())
    }
}
