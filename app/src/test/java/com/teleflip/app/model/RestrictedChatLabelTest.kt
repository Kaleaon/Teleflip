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
            RestrictedChatLabel.metaSuffix(1),
        )
        assertEquals(
            "warning, Telegram restricted this chat",
            RestrictedChatLabel.contentDescription(1),
        )
        assertEquals(
            " · sensitive content",
            RestrictedChatLabel.metaSuffix(2),
        )
        assertEquals(
            "warning, this chat has sensitive content",
            RestrictedChatLabel.contentDescription(2),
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
        assertNull(RestrictedChatLabel.metaSuffix(0))
        assertNull(RestrictedChatLabel.contentDescription(0))
        assertNull(RestrictedChatLabel.metaSuffix(3))
        assertNull(RestrictedChatLabel.contentDescription(3))
    }
}
