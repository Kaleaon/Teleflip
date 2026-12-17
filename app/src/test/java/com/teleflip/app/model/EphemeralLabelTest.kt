package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EphemeralLabelTest {
    @Test
    fun ordinaryMessageRendersNothing() {
        assertNull(EphemeralLabel.metaSuffix(false))
        assertNull(EphemeralLabel.contentDescription(false))
    }

    @Test
    fun ephemeralMessageIsNamed() {
        assertEquals(
            " · only visible to you",
            EphemeralLabel.metaSuffix(true),
        )
        assertEquals(
            "only visible to you",
            EphemeralLabel.contentDescription(true),
        )
    }
}
