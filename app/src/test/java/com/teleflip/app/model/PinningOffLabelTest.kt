package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinningOffLabelTest {
    @Test
    fun pinningOffAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no pinning",
            PinningOffLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you cannot pin messages in this group",
            PinningOffLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun pinningAllowedRendersNothing() {
        assertNull(PinningOffLabel.metaSuffix(false).resolveForTest())
        assertNull(PinningOffLabel.contentDescription(false).resolveForTest())
    }
}
