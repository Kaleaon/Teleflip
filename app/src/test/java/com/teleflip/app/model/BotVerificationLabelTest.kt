package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotVerificationLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · bot-verified",
            BotVerificationLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "verified by a bot",
            BotVerificationLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(BotVerificationLabel.metaSuffix(false).resolveForTest())
        assertNull(BotVerificationLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun customIconShowsSuffixAndSpokenHint() {
        assertEquals(true, BotVerificationIconLabel.hasIcon(123L))
        assertEquals(false, BotVerificationIconLabel.hasIcon(0L))
        assertEquals(false, BotVerificationIconLabel.hasIcon(null))
        assertEquals(" \u00b7 bot verification icon", BotVerificationIconLabel.metaSuffix(true).resolveForTest())
        assertEquals("has a custom bot verification icon", BotVerificationIconLabel.contentDescription(true).resolveForTest())
        assertNull(BotVerificationIconLabel.metaSuffix(false).resolveForTest())
        assertNull(BotVerificationIconLabel.contentDescription(false).resolveForTest())
    }
}
