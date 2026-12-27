package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotVerificationDescriptionLabelTest {
    @Test
    fun descriptionShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 verification description: Verified as the official channel",
            BotVerificationDescriptionLabel.metaSuffix("Verified as the official channel").resolveForTest(),
        )
        assertEquals(
            "verification description: Verified as the official channel",
            BotVerificationDescriptionLabel.contentDescription("  Verified as the official channel  ").resolveForTest(),
        )
    }

    @Test
    fun normalizeCollapsesWhitespaceToOneLine() {
        assertEquals("Verified as\nthe official channel".replace("\n", " "), BotVerificationDescriptionLabel.normalize(" Verified as\n  the official channel "))
    }

    @Test
    fun blankOrUnknownRendersNothing() {
        assertEquals("", BotVerificationDescriptionLabel.normalize(null))
        assertNull(BotVerificationDescriptionLabel.metaSuffix("").resolveForTest())
        assertNull(BotVerificationDescriptionLabel.contentDescription("   ").resolveForTest())
    }
}
