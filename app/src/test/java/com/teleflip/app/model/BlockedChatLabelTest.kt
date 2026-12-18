package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlockedChatLabelTest {
    @Test
    fun unblockedChatRendersNothing() {
        assertNull(BlockedChatLabel.metaSuffix(BlockedChatLabel.NONE))
        assertNull(BlockedChatLabel.contentDescription(BlockedChatLabel.NONE))
        assertNull(BlockedChatLabel.metaSuffix(99))
        assertNull(BlockedChatLabel.contentDescription(-1))
    }

    @Test
    fun blockedChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · blocked",
            BlockedChatLabel.metaSuffix(BlockedChatLabel.MAIN),
        )
        assertEquals(
            "blocked",
            BlockedChatLabel.contentDescription(BlockedChatLabel.MAIN),
        )
    }

    @Test
    fun storiesBlockedChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · stories blocked",
            BlockedChatLabel.metaSuffix(BlockedChatLabel.STORIES),
        )
        assertEquals(
            "stories blocked",
            BlockedChatLabel.contentDescription(BlockedChatLabel.STORIES),
        )
    }
}
