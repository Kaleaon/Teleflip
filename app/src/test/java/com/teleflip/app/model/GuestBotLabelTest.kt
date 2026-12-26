package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuestBotLabelTest {
    @Test
    fun ordinaryMessageRendersNothing() {
        assertNull(GuestBotLabel.metaSuffix(false).resolveForTest())
        assertNull(GuestBotLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun guestBotIsNamed() {
        assertEquals(
            " · via guest bot",
            GuestBotLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "sent by a guest bot",
            GuestBotLabel.contentDescription(true).resolveForTest(),
        )
    }
}
