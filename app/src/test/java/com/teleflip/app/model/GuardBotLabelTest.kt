package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuardBotLabelTest {
    @Test
    fun guardedShowsSuffixAndSpokenHint() {
        assertEquals(
            " · guard bot",
            GuardBotLabel.metaSuffix(true),
        )
        assertEquals(
            "guard bot",
            GuardBotLabel.contentDescription(true),
        )
    }

    @Test
    fun unguardedOrUnknownRendersNothing() {
        assertNull(GuardBotLabel.metaSuffix(false))
        assertNull(GuardBotLabel.contentDescription(false))
    }
}
