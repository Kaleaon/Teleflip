package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollMediaLabelTest {
    @Test
    fun knownKindsAreNamed() {
        assertEquals("Attached: photo", PollMediaLabel.line("photo"))
        assertEquals("Attached: video", PollMediaLabel.line("video"))
        assertEquals("Attached: link", PollMediaLabel.line("link"))
    }

    @Test
    fun kindIsNormalised() {
        assertEquals("Attached: photo", PollMediaLabel.line("  Photo  "))
    }

    @Test
    fun unknownKindStillSaysMediaAttached() {
        assertEquals("Attached: media", PollMediaLabel.line("media"))
        assertEquals("Attached: media", PollMediaLabel.line("hologram"))
    }

    @Test
    fun noMediaRendersNothing() {
        assertNull(PollMediaLabel.line(""))
        assertNull(PollMediaLabel.line("   "))
    }

    @Test
    fun messageDefaultsToNoPollMedia() {
        assertEquals("", MessageModel(id = 1L, chatId = 2L, senderName = "A", text = "", time = "", isOutbound = false).pollMediaKind)
    }
}
