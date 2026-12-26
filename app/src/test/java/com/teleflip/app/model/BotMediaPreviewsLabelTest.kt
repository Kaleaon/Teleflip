package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotMediaPreviewsLabelTest {
    @Test
    fun mediaPreviewsShowSuffixAndSpokenHint() {
        assertEquals(" · bot has media previews", BotMediaPreviewsLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot has media previews", BotMediaPreviewsLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotMediaPreviewsLabel.metaSuffix(false).resolveForTest())
        assertNull(BotMediaPreviewsLabel.contentDescription(false).resolveForTest())
    }
}
