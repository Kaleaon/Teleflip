package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollDescriptionLabelTest {
    @Test
    fun descriptionIsTrimmedAndShown() {
        assertEquals("Pick one.", PollDescriptionLabel.normalize("  Pick one.  "))
        assertEquals("Pick one.", PollDescriptionLabel.line(" Pick one. ").resolveForTest())
    }

    @Test
    fun innerLineBreaksAreKept() {
        assertEquals("First\nSecond", PollDescriptionLabel.line("First\nSecond").resolveForTest())
    }

    @Test
    fun noDescriptionRendersNothing() {
        assertEquals("", PollDescriptionLabel.normalize(null))
        assertEquals("", PollDescriptionLabel.normalize("   "))
        assertNull(PollDescriptionLabel.line("").resolveForTest())
    }

    @Test
    fun messageDefaultsToNoDescription() {
        assertEquals("", MessageModel(id = 1L, chatId = 2L, senderName = "A", text = "", time = "", isOutbound = false).pollDescription)
    }
}
