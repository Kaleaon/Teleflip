package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoChatLabelTest {
    @Test
    fun noVideoChatRendersNothing() {
        assertNull(VideoChatLabel.metaSuffix(VideoChatLabel.NONE))
        assertNull(VideoChatLabel.contentDescription(VideoChatLabel.NONE))
        assertNull(VideoChatLabel.metaSuffix(99))
        assertNull(VideoChatLabel.contentDescription(-1))
    }

    @Test
    fun emptyVideoChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · video chat",
            VideoChatLabel.metaSuffix(VideoChatLabel.EMPTY),
        )
        assertEquals(
            "video chat",
            VideoChatLabel.contentDescription(VideoChatLabel.EMPTY),
        )
    }

    @Test
    fun defaultParticipantRendersSuffixAndSpokenForm() {
        assertEquals(" · video chat default participant", VideoChatLabel.defaultParticipantMetaSuffix(true))
        assertEquals("video chat default participant set", VideoChatLabel.defaultParticipantContentDescription(true))
        assertNull(VideoChatLabel.defaultParticipantMetaSuffix(false))
        assertNull(VideoChatLabel.defaultParticipantContentDescription(false))
    }

    @Test
    fun liveVideoChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · live video chat",
            VideoChatLabel.metaSuffix(VideoChatLabel.LIVE),
        )
        assertEquals(
            "live video chat",
            VideoChatLabel.contentDescription(VideoChatLabel.LIVE),
        )
    }
}
