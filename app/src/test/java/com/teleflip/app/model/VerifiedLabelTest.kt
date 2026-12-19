package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerifiedLabelTest {
    @Test
    fun verifiedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " · verified",
            VerifiedLabel.metaSuffix(isVerified = true),
        )
        assertEquals(
            "verified",
            VerifiedLabel.contentDescription(isVerified = true),
        )
    }

    @Test
    fun unverifiedChatStaysSilent() {
        assertNull(VerifiedLabel.metaSuffix(isVerified = false))
        assertNull(VerifiedLabel.contentDescription(isVerified = false))
    }
}
