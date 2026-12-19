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
}
