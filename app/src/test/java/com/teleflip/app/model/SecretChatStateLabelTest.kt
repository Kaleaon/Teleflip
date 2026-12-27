package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecretChatStateLabelTest {
    @Test
    fun pendingAndClosedShowSuffixAndSpokenHint() {
        assertEquals(SecretChatStateLabel.PENDING, SecretChatStateLabel.stateOf(true, false))
        assertEquals(SecretChatStateLabel.CLOSED, SecretChatStateLabel.stateOf(false, true))
        assertEquals(" \u00b7 secret chat pending", SecretChatStateLabel.metaSuffix(1).resolveForTest())
        assertEquals(" \u00b7 secret chat closed", SecretChatStateLabel.metaSuffix(2).resolveForTest())
        assertEquals(
            "secret chat pending, not accepted yet",
            SecretChatStateLabel.contentDescription(1).resolveForTest(),
        )
        assertEquals("secret chat closed", SecretChatStateLabel.contentDescription(2).resolveForTest())
    }

    @Test
    fun readyAndUnknownRenderNothing() {
        assertEquals(0, SecretChatStateLabel.stateOf(false, false))
        assertNull(SecretChatStateLabel.metaSuffix(0).resolveForTest())
        assertNull(SecretChatStateLabel.contentDescription(0).resolveForTest())
        assertNull(SecretChatStateLabel.metaSuffix(99).resolveForTest())
        assertNull(SecretChatStateLabel.contentDescription(99).resolveForTest())
    }
}
