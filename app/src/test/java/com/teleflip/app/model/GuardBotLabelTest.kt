package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuardBotLabelTest {
    @Test
    fun guardedShowsSuffixAndSpokenHint() {
        assertEquals(
            " · guard bot",
            GuardBotLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "guard bot",
            GuardBotLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun unguardedOrUnknownRendersNothing() {
        assertNull(GuardBotLabel.metaSuffix(false).resolveForTest())
        assertNull(GuardBotLabel.contentDescription(false).resolveForTest())
    }
}
