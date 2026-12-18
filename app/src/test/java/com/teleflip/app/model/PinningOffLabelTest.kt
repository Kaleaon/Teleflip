package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinningOffLabelTest {
    @Test
    fun pinningOffAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no pinning",
            PinningOffLabel.metaSuffix(true),
        )
        assertEquals(
            "you cannot pin messages in this group",
            PinningOffLabel.contentDescription(true),
        )
    }

    @Test
    fun pinningAllowedRendersNothing() {
        assertNull(PinningOffLabel.metaSuffix(false))
        assertNull(PinningOffLabel.contentDescription(false))
    }
}
