package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestrictedChatLabelTest {
    @Test
    fun restrictedAndSensitiveAddSuffixAndSpokenWarning() {
        assertEquals(
            1,
            RestrictedChatLabel.stateOf(
                hasRestriction = true,
                hasSensitiveContent = false,
            ),
        )
        assertEquals(
            2,
            RestrictedChatLabel.stateOf(
                hasRestriction = true,
                hasSensitiveContent = true,
            ),
        )
        assertEquals(
            " · restricted",
            RestrictedChatLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "warning, Telegram restricted this chat",
            RestrictedChatLabel.contentDescription(1).resolveForTest(),
        )
        assertEquals(
            " · sensitive content",
            RestrictedChatLabel.metaSuffix(2).resolveForTest(),
        )
        assertEquals(
            "warning, this chat has sensitive content",
            RestrictedChatLabel.contentDescription(2).resolveForTest(),
        )
    }

    @Test
    fun unmarkedRendersNothingAndSensitiveWins() {
        assertEquals(
            0,
            RestrictedChatLabel.stateOf(
                hasRestriction = false,
                hasSensitiveContent = false,
            ),
        )
        assertEquals(
            2,
            RestrictedChatLabel.stateOf(
                hasRestriction = false,
                hasSensitiveContent = true,
            ),
        )
        assertNull(RestrictedChatLabel.metaSuffix(0).resolveForTest())
        assertNull(RestrictedChatLabel.contentDescription(0).resolveForTest())
        assertNull(RestrictedChatLabel.metaSuffix(3).resolveForTest())
        assertNull(RestrictedChatLabel.contentDescription(3).resolveForTest())
    }
}
