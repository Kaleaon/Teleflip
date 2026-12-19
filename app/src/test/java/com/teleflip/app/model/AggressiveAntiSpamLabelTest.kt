package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AggressiveAntiSpamLabelTest {
    @Test
    fun aggressiveAntiSpamShowsSuffixAndSpokenHint() {
        assertEquals(
            " · aggressive anti-spam",
            AggressiveAntiSpamLabel.metaSuffix(true),
        )
        assertEquals(
            "aggressive anti-spam enabled",
            AggressiveAntiSpamLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryAntiSpamRendersNothing() {
        assertNull(AggressiveAntiSpamLabel.metaSuffix(false))
        assertNull(AggressiveAntiSpamLabel.contentDescription(false))
    }
}
