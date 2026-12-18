package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerificationWarningLabelTest {
    @Test
    fun scamAndFakeAddSuffixAndSpokenWarning() {
        assertEquals(1, VerificationWarningLabel.stateOf(isScam = true, isFake = false))
        assertEquals(2, VerificationWarningLabel.stateOf(isScam = false, isFake = true))
        assertEquals(
            " · scam warning",
            VerificationWarningLabel.metaSuffix(1),
        )
        assertEquals(
            "warning, Telegram marked this chat as a scam",
            VerificationWarningLabel.contentDescription(1),
        )
        assertEquals(
            " · fake warning",
            VerificationWarningLabel.metaSuffix(2),
        )
        assertEquals(
            "warning, Telegram marked this chat as fake",
            VerificationWarningLabel.contentDescription(2),
        )
    }

    @Test
    fun unmarkedRendersNothingAndScamWins() {
        assertEquals(0, VerificationWarningLabel.stateOf(isScam = false, isFake = false))
        assertEquals(1, VerificationWarningLabel.stateOf(isScam = true, isFake = true))
        assertNull(VerificationWarningLabel.metaSuffix(0))
        assertNull(VerificationWarningLabel.contentDescription(0))
        assertNull(VerificationWarningLabel.metaSuffix(3))
        assertNull(VerificationWarningLabel.contentDescription(3))
    }
}
