// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for the read-receipt gate (Joe-reported 1.0.7 bug
 * (d)). Pins the rule that a message is marked read only while the
 * conversation screen is current AND the activity is resumed — the
 * backgrounded-conversation case (End key, flip closed, screen off)
 * must never mark read.
 */
class ChatReadGateTest {
    @Test
    fun marksReadOnlyWhenConversationIsResumed() {
        assertTrue(ChatReadGate.shouldMarkAsRead(isConversationScreen = true, isActivityResumed = true))
    }

    @Test
    fun backgroundedConversationDoesNotMarkRead() {
        assertFalse(ChatReadGate.shouldMarkAsRead(isConversationScreen = true, isActivityResumed = false))
    }

    @Test
    fun chatListDoesNotMarkRead() {
        assertFalse(ChatReadGate.shouldMarkAsRead(isConversationScreen = false, isActivityResumed = true))
    }

    @Test
    fun backgroundedChatListDoesNotMarkRead() {
        assertFalse(ChatReadGate.shouldMarkAsRead(isConversationScreen = false, isActivityResumed = false))
    }

    // Dec 9 2026 OOM: id selection must stay bounded and watermarked
    // however long the loaded history is.
    private fun ids(
        inbound: List<Long>,
        watermark: Long,
    ): LongArray =
        ChatReadGate.idsToMarkRead(
            count = inbound.size,
            idAt = { inbound[it] },
            isOutboundAt = { false },
            alreadyMarkedUpTo = watermark,
        )

    @Test
    fun onlyFreshInboundIdsAreMarked() {
        val mixed = listOf(10L, 11L, 12L, 13L)
        val result =
            ChatReadGate.idsToMarkRead(
                count = mixed.size,
                idAt = { mixed[it] },
                isOutboundAt = { it == 2 },
                alreadyMarkedUpTo = 10L,
            )
        assertArrayEquals(longArrayOf(11L, 13L), result)
    }

    @Test
    fun nothingFreshMarksNothing() {
        assertEquals(0, ids(listOf(1L, 2L, 3L), watermark = 3L).size)
        assertEquals(0, ids(emptyList(), watermark = 0L).size)
    }

    @Test
    fun longHistoryIsCappedToNewestIds() {
        val history = (1L..12_000L).toList()
        val result = ids(history, watermark = 0L)
        assertEquals(ChatReadGate.MAX_IDS_PER_MARK, result.size)
        assertEquals(12_000L, result.last())
        assertEquals(12_000L - ChatReadGate.MAX_IDS_PER_MARK + 1, result.first())
    }

    @Test
    fun visibleReadCountReturnsZeroWhenNothingVisibleOrFocused() {
        assertEquals(0, ChatReadGate.visibleReadCount(totalCount = 10, lastVisiblePosition = -1, focusedPosition = -1))
        assertEquals(0, ChatReadGate.visibleReadCount(totalCount = 0, lastVisiblePosition = 3, focusedPosition = 2))
    }

    @Test
    fun visibleReadCountUsesMaxOfViewportAndFocusClampedToTotal() {
        assertEquals(4, ChatReadGate.visibleReadCount(totalCount = 10, lastVisiblePosition = 3, focusedPosition = 1))
        assertEquals(6, ChatReadGate.visibleReadCount(totalCount = 10, lastVisiblePosition = 2, focusedPosition = 5))
        assertEquals(10, ChatReadGate.visibleReadCount(totalCount = 10, lastVisiblePosition = 15, focusedPosition = 9))
    }

    @Test
    fun viewportBoundedIdsToMarkReadExcludesMessagesBelowViewport() {
        val messageIds = listOf(101L, 102L, 103L, 104L, 105L)
        val count = ChatReadGate.visibleReadCount(totalCount = messageIds.size, lastVisiblePosition = 1, focusedPosition = 0)
        val result =
            ChatReadGate.idsToMarkRead(
                count = count,
                idAt = { messageIds[it] },
                isOutboundAt = { false },
                alreadyMarkedUpTo = 0L,
            )
        assertArrayEquals(longArrayOf(101L, 102L), result)
    }
}
