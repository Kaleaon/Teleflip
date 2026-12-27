package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollMediaLabelTest {
    @Test
    fun knownKindsAreNamed() {
        assertEquals("Attached: photo", PollMediaLabel.line("photo").resolveForTest())
        assertEquals("Attached: video", PollMediaLabel.line("video").resolveForTest())
        assertEquals("Attached: link", PollMediaLabel.line("link").resolveForTest())
    }

    @Test
    fun kindIsNormalised() {
        assertEquals("Attached: photo", PollMediaLabel.line("  Photo  ").resolveForTest())
    }

    @Test
    fun unknownKindStillSaysMediaAttached() {
        assertEquals("Attached: media", PollMediaLabel.line("media").resolveForTest())
        assertEquals("Attached: media", PollMediaLabel.line("hologram").resolveForTest())
    }

    @Test
    fun noMediaRendersNothing() {
        assertNull(PollMediaLabel.line("").resolveForTest())
        assertNull(PollMediaLabel.line("   ").resolveForTest())
    }

    @Test
    fun messageDefaultsToNoPollMedia() {
        assertEquals("", MessageModel(id = 1L, chatId = 2L, senderName = "A", text = "", time = "", isOutbound = false).pollMediaKind)
    }
}
