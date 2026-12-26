package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AggressiveAntiSpamLabelTest {
    @Test
    fun aggressiveAntiSpamShowsSuffixAndSpokenHint() {
        assertEquals(
            " · aggressive anti-spam",
            AggressiveAntiSpamLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "aggressive anti-spam enabled",
            AggressiveAntiSpamLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryAntiSpamRendersNothing() {
        assertNull(AggressiveAntiSpamLabel.metaSuffix(false).resolveForTest())
        assertNull(AggressiveAntiSpamLabel.contentDescription(false).resolveForTest())
    }
}
