package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotVerificationLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · bot-verified",
            BotVerificationLabel.metaSuffix(true),
        )
        assertEquals(
            "verified by a bot",
            BotVerificationLabel.contentDescription(true),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(BotVerificationLabel.metaSuffix(false))
        assertNull(BotVerificationLabel.contentDescription(false))
    }

    @Test
    fun customIconShowsSuffixAndSpokenHint() {
        assertEquals(true, BotVerificationIconLabel.hasIcon(123L))
        assertEquals(false, BotVerificationIconLabel.hasIcon(0L))
        assertEquals(false, BotVerificationIconLabel.hasIcon(null))
        assertEquals(" \u00b7 bot verification icon", BotVerificationIconLabel.metaSuffix(true))
        assertEquals("has a custom bot verification icon", BotVerificationIconLabel.contentDescription(true))
        assertNull(BotVerificationIconLabel.metaSuffix(false))
        assertNull(BotVerificationIconLabel.contentDescription(false))
    }
}
