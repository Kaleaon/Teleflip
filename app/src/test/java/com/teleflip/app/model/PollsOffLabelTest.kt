package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollsOffLabelTest {
    @Test
    fun pollsOffAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no polls",
            PollsOffLabel.metaSuffix(true),
        )
        assertEquals(
            "you cannot send polls in this group",
            PollsOffLabel.contentDescription(true),
        )
    }

    @Test
    fun pollsAllowedRendersNothing() {
        assertNull(PollsOffLabel.metaSuffix(false))
        assertNull(PollsOffLabel.contentDescription(false))
    }
}
