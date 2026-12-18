package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlowModeLabelTest {
    @Test
    fun slowModeGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 slow mode",
            SlowModeLabel.metaSuffix(true),
        )
        assertEquals(
            "slow mode on",
            SlowModeLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(SlowModeLabel.metaSuffix(false))
        assertNull(SlowModeLabel.contentDescription(false))
    }
}
