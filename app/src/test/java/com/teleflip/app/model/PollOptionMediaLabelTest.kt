package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollOptionMediaLabelTest {
    @Test
    fun knownKindsShowLabelAndSuffix() {
        assertEquals("has photo", PollOptionMediaLabel.mediaLabel("photo"))
        assertEquals(" · has video", PollOptionMediaLabel.lineSuffix("video"))
        assertEquals("has link", PollOptionMediaLabel.mediaLabel(" Link "))
    }

    @Test
    fun unknownKindStillSaysMediaAttached() {
        assertEquals("has media", PollOptionMediaLabel.mediaLabel("media"))
        assertEquals(" · has media", PollOptionMediaLabel.lineSuffix("hologram"))
    }

    @Test
    fun noMediaRendersNothing() {
        assertNull(PollOptionMediaLabel.mediaLabel(""))
        assertEquals("", PollOptionMediaLabel.lineSuffix("  "))
    }

    @Test
    fun pollOptionDefaultsToNoMedia() {
        val option = PollOption(text = "Red")
        assertEquals("", option.mediaKind)
        assertEquals(" · has photo", PollOptionMediaLabel.lineSuffix(option.copy(mediaKind = "photo").mediaKind))
    }
}
