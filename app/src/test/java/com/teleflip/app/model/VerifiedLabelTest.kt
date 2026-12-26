package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerifiedLabelTest {
    @Test
    fun verifiedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " · verified",
            VerifiedLabel.metaSuffix(isVerified = true).resolveForTest(),
        )
        assertEquals(
            "verified",
            VerifiedLabel.contentDescription(isVerified = true).resolveForTest(),
        )
    }

    @Test
    fun unverifiedChatStaysSilent() {
        assertNull(VerifiedLabel.metaSuffix(isVerified = false).resolveForTest())
        assertNull(VerifiedLabel.contentDescription(isVerified = false).resolveForTest())
    }
}
