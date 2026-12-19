package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AntiSpamToggleLabelTest {
    @Test
    fun canToggleShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can toggle anti-spam",
            AntiSpamToggleLabel.metaSuffix(true),
        )
        assertEquals(
            "you can toggle aggressive anti-spam",
            AntiSpamToggleLabel.contentDescription(true),
        )
    }

    @Test
    fun cannotToggleOrUnknownRendersNothing() {
        assertNull(AntiSpamToggleLabel.metaSuffix(false))
        assertNull(AntiSpamToggleLabel.contentDescription(false))
    }
}
