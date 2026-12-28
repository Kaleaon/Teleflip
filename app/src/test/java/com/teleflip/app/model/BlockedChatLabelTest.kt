package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlockedChatLabelTest {
    @Test
    fun unblockedChatRendersNothing() {
        assertNull(BlockedChatLabel.metaSuffix(BlockedChatLabel.NONE).resolveForTest())
        assertNull(BlockedChatLabel.contentDescription(BlockedChatLabel.NONE).resolveForTest())
        assertNull(BlockedChatLabel.metaSuffix(99).resolveForTest())
        assertNull(BlockedChatLabel.contentDescription(-1).resolveForTest())
    }

    @Test
    fun blockedChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · blocked",
            BlockedChatLabel.metaSuffix(BlockedChatLabel.MAIN).resolveForTest(),
        )
        assertEquals(
            "blocked",
            BlockedChatLabel.contentDescription(BlockedChatLabel.MAIN).resolveForTest(),
        )
    }

    @Test
    fun storiesBlockedChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · stories blocked",
            BlockedChatLabel.metaSuffix(BlockedChatLabel.STORIES).resolveForTest(),
        )
        assertEquals(
            "stories blocked",
            BlockedChatLabel.contentDescription(BlockedChatLabel.STORIES).resolveForTest(),
        )
    }
}
