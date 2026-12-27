package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoChatLabelTest {
    @Test
    fun noVideoChatRendersNothing() {
        assertNull(VideoChatLabel.metaSuffix(VideoChatLabel.NONE).resolveForTest())
        assertNull(VideoChatLabel.contentDescription(VideoChatLabel.NONE).resolveForTest())
        assertNull(VideoChatLabel.metaSuffix(99).resolveForTest())
        assertNull(VideoChatLabel.contentDescription(-1).resolveForTest())
    }

    @Test
    fun emptyVideoChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · video chat",
            VideoChatLabel.metaSuffix(VideoChatLabel.EMPTY).resolveForTest(),
        )
        assertEquals(
            "video chat",
            VideoChatLabel.contentDescription(VideoChatLabel.EMPTY).resolveForTest(),
        )
    }

    @Test
    fun defaultParticipantRendersSuffixAndSpokenForm() {
        assertEquals(" · video chat default participant", VideoChatLabel.defaultParticipantMetaSuffix(true).resolveForTest())
        assertEquals("video chat default participant set", VideoChatLabel.defaultParticipantContentDescription(true).resolveForTest())
        assertNull(VideoChatLabel.defaultParticipantMetaSuffix(false).resolveForTest())
        assertNull(VideoChatLabel.defaultParticipantContentDescription(false).resolveForTest())
    }

    @Test
    fun liveVideoChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · live video chat",
            VideoChatLabel.metaSuffix(VideoChatLabel.LIVE).resolveForTest(),
        )
        assertEquals(
            "live video chat",
            VideoChatLabel.contentDescription(VideoChatLabel.LIVE).resolveForTest(),
        )
    }
}
