package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotMediaPreviewsLabelTest {
    @Test
    fun mediaPreviewsShowSuffixAndSpokenHint() {
        assertEquals(" · bot has media previews", BotMediaPreviewsLabel.metaSuffix(true))
        assertEquals("bot has media previews", BotMediaPreviewsLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotMediaPreviewsLabel.metaSuffix(false))
        assertNull(BotMediaPreviewsLabel.contentDescription(false))
    }
}
