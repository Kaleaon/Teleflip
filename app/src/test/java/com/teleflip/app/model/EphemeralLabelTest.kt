package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EphemeralLabelTest {
    @Test
    fun ordinaryMessageRendersNothing() {
        assertNull(EphemeralLabel.metaSuffix(false).resolveForTest())
        assertNull(EphemeralLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun ephemeralMessageIsNamed() {
        assertEquals(
            " · only visible to you",
            EphemeralLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "only visible to you",
            EphemeralLabel.contentDescription(true).resolveForTest(),
        )
    }
}
