package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlowModeLabelTest {
    @Test
    fun slowModeGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 slow mode",
            SlowModeLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "slow mode on",
            SlowModeLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(SlowModeLabel.metaSuffix(false).resolveForTest())
        assertNull(SlowModeLabel.contentDescription(false).resolveForTest())
    }
}
