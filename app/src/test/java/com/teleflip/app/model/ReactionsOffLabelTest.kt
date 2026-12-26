package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReactionsOffLabelTest {
    @Test
    fun reactionsOffAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no reactions",
            ReactionsOffLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "reactions are turned off in this group",
            ReactionsOffLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun reactionsAllowedRendersNothing() {
        assertNull(ReactionsOffLabel.metaSuffix(false).resolveForTest())
        assertNull(ReactionsOffLabel.contentDescription(false).resolveForTest())
    }
}
