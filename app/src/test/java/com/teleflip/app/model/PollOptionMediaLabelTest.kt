package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollOptionMediaLabelTest {
    @Test
    fun knownKindsShowLabelAndSuffix() {
        assertEquals("has photo", PollOptionMediaLabel.mediaLabel("photo").resolveForTest())
        assertEquals(" · has video", PollOptionMediaLabel.lineSuffix("video").resolveForTest())
        assertEquals("has link", PollOptionMediaLabel.mediaLabel(" Link ").resolveForTest())
    }

    @Test
    fun unknownKindStillSaysMediaAttached() {
        assertEquals("has media", PollOptionMediaLabel.mediaLabel("media").resolveForTest())
        assertEquals(" · has media", PollOptionMediaLabel.lineSuffix("hologram").resolveForTest())
    }

    @Test
    fun noMediaRendersNothing() {
        assertNull(PollOptionMediaLabel.mediaLabel("").resolveForTest())
        assertEquals("", PollOptionMediaLabel.lineSuffix("  ").resolveForTest())
    }

    @Test
    fun pollOptionDefaultsToNoMedia() {
        val option = PollOption(text = "Red")
        assertEquals("", option.mediaKind)
        assertEquals(" · has photo", PollOptionMediaLabel.lineSuffix(option.copy(mediaKind = "photo").mediaKind).resolveForTest())
    }
}
