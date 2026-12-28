package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatUnreadCountsLabelTest {
    @Test
    fun allZeroRendersNothing() {
        assertNull(ChatUnreadCountsLabel.metaSuffix(0, 0, 0).resolveForTest())
        assertNull(ChatUnreadCountsLabel.contentDescription(0, 0, 0).resolveForTest())
        assertNull(ChatUnreadCountsLabel.metaSuffix(-1, -1, -1).resolveForTest())
        assertNull(ChatUnreadCountsLabel.contentDescription(-1, -1, -1).resolveForTest())
    }

    @Test
    fun hasAnyTracksPositiveCounts() {
        assertFalse(ChatUnreadCountsLabel.hasAny(0, 0, 0))
        assertTrue(ChatUnreadCountsLabel.hasAny(1, 0, 0))
        assertTrue(ChatUnreadCountsLabel.hasAny(0, 1, 0))
        assertTrue(ChatUnreadCountsLabel.hasAny(0, 0, 1))
    }

    @Test
    fun mentionsRenderAtCountAndSpokenForm() {
        assertEquals(" · @2", ChatUnreadCountsLabel.metaSuffix(2, 0, 0).resolveForTest())
        assertEquals(
            "1 unread mention",
            ChatUnreadCountsLabel.contentDescription(1, 0, 0).resolveForTest(),
        )
        assertEquals(
            "2 unread mentions",
            ChatUnreadCountsLabel.contentDescription(2, 0, 0).resolveForTest(),
        )
    }

    @Test
    fun reactionsAndPollVotesRenderSingularAndPlural() {
        assertEquals(
            " · 1 reaction · 1 poll vote",
            ChatUnreadCountsLabel.metaSuffix(0, 1, 1).resolveForTest(),
        )
        assertEquals(
            " · 3 reactions · 2 poll votes",
            ChatUnreadCountsLabel.metaSuffix(0, 3, 2).resolveForTest(),
        )
        assertEquals(
            "1 unread reaction, 1 unread poll vote",
            ChatUnreadCountsLabel.contentDescription(0, 1, 1).resolveForTest(),
        )
    }

    @Test
    fun allThreeCombineInOrder() {
        assertEquals(
            " · @2 · 1 reaction · 2 poll votes",
            ChatUnreadCountsLabel.metaSuffix(2, 1, 2).resolveForTest(),
        )
        assertEquals(
            "2 unread mentions, 1 unread reaction, 2 unread poll votes",
            ChatUnreadCountsLabel.contentDescription(2, 1, 2).resolveForTest(),
        )
    }
}
