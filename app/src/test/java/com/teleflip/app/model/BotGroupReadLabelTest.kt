package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotGroupReadLabelTest {
    @Test
    fun privacyModeOffShowsSuffixAndSpokenHint() {
        assertEquals(" \u00b7 bot reads all group messages", BotGroupReadLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot reads all group messages", BotGroupReadLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrPrivacyModeOnRendersNothing() {
        assertNull(BotGroupReadLabel.metaSuffix(false).resolveForTest())
        assertNull(BotGroupReadLabel.contentDescription(false).resolveForTest())
    }
}
