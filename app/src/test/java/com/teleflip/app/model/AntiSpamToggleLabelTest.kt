package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AntiSpamToggleLabelTest {
    @Test
    fun canToggleShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can toggle anti-spam",
            AntiSpamToggleLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you can toggle aggressive anti-spam",
            AntiSpamToggleLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun cannotToggleOrUnknownRendersNothing() {
        assertNull(AntiSpamToggleLabel.metaSuffix(false).resolveForTest())
        assertNull(AntiSpamToggleLabel.contentDescription(false).resolveForTest())
    }
}
