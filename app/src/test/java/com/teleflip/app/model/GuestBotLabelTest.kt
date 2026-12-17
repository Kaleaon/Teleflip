package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuestBotLabelTest {
    @Test
    fun ordinaryMessageRendersNothing() {
        assertNull(GuestBotLabel.metaSuffix(false))
        assertNull(GuestBotLabel.contentDescription(false))
    }

    @Test
    fun guestBotIsNamed() {
        assertEquals(
            " · via guest bot",
            GuestBotLabel.metaSuffix(true),
        )
        assertEquals(
            "sent by a guest bot",
            GuestBotLabel.contentDescription(true),
        )
    }
}
