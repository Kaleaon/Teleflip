// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnreadDividerPolicyTest {
    private fun msg(
        id: Long,
        isOutbound: Boolean = false,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 1L,
            senderName = if (isOutbound) "You" else "Maya",
            text = "Message #$id",
            time = "14:18",
            isOutbound = isOutbound,
        )

    @Test
    fun shouldAnchorOnlyForUnreadNonTopicChatWithoutTarget() {
        assertTrue(
            UnreadDividerPolicy.shouldAnchorToUnread(
                unreadCount = 5,
                lastReadInboxMessageId = 100L,
                targetMessageId = null,
                activeTopicId = 0L,
            ),
        )
        assertFalse(
            UnreadDividerPolicy.shouldAnchorToUnread(
                unreadCount = 0,
                lastReadInboxMessageId = 100L,
                targetMessageId = null,
                activeTopicId = 0L,
            ),
        )
        assertFalse(
            UnreadDividerPolicy.shouldAnchorToUnread(
                unreadCount = 5,
                lastReadInboxMessageId = 0L,
                targetMessageId = null,
                activeTopicId = 0L,
            ),
        )
        assertFalse(
            UnreadDividerPolicy.shouldAnchorToUnread(
                unreadCount = 5,
                lastReadInboxMessageId = 100L,
                targetMessageId = 105L,
                activeTopicId = 0L,
            ),
        )
        assertFalse(
            UnreadDividerPolicy.shouldAnchorToUnread(
                unreadCount = 5,
                lastReadInboxMessageId = 100L,
                targetMessageId = null,
                activeTopicId = 42L,
            ),
        )
    }

    @Test
    fun firstUnreadIndexFindsFirstIncomingMessageAfterCursorAndSkipsOutbound() {
        val list =
            listOf(
                msg(10L, isOutbound = false),
                msg(20L, isOutbound = false),
                msg(25L, isOutbound = true),
                msg(30L, isOutbound = false),
                msg(40L, isOutbound = false),
            )
        assertEquals(3, UnreadDividerPolicy.firstUnreadIndex(list, lastReadInboxMessageId = 20L, unreadCount = 2))
        assertEquals(-1, UnreadDividerPolicy.firstUnreadIndex(list, lastReadInboxMessageId = 40L, unreadCount = 1))
        assertEquals(-1, UnreadDividerPolicy.firstUnreadIndex(list, lastReadInboxMessageId = 20L, unreadCount = 0))
        assertEquals(-1, UnreadDividerPolicy.firstUnreadIndex(list, lastReadInboxMessageId = 0L, unreadCount = 2))
    }

    @Test
    fun hasLoadedUnreadBoundaryDetectsTruncatedTail() {
        val cachedTail = (71L..100L).map { msg(it) }
        assertFalse(UnreadDividerPolicy.hasLoadedUnreadBoundary(cachedTail, lastReadInboxMessageId = 40L))

        val aroundBoundary = (25L..55L).map { msg(it) }
        assertTrue(UnreadDividerPolicy.hasLoadedUnreadBoundary(aroundBoundary, lastReadInboxMessageId = 40L))
        assertFalse(UnreadDividerPolicy.hasLoadedUnreadBoundary(emptyList(), lastReadInboxMessageId = 40L))
    }

    @Test
    fun dividerLabelShowsOnlyAboveFirstUnreadIncomingMessage() {
        val list =
            listOf(
                msg(10L, isOutbound = false),
                msg(20L, isOutbound = false),
                msg(25L, isOutbound = true),
                msg(30L, isOutbound = false),
                msg(40L, isOutbound = false),
            )
        assertNull(UnreadDividerPolicy.dividerLabel(list, 0, 20L, 2))
        assertNull(UnreadDividerPolicy.dividerLabel(list, 1, 20L, 2))
        assertNull(UnreadDividerPolicy.dividerLabel(list, 2, 20L, 2))
        assertEquals(UnreadDividerPolicy.DIVIDER_LABEL, UnreadDividerPolicy.dividerLabel(list, 3, 20L, 2))
        assertNull(UnreadDividerPolicy.dividerLabel(list, 4, 20L, 2))
        assertNull(UnreadDividerPolicy.dividerLabel(list, 3, 20L, 0))
        assertNull(UnreadDividerPolicy.dividerLabel(list, -1, 20L, 2))
    }

    @Test
    fun jumpToBottomLabelFormatsUnreadCount() {
        assertEquals("⬇ 14 unread", UnreadDividerPolicy.jumpToBottomLabel(14))
        assertEquals("⬇ Jump to Bottom", UnreadDividerPolicy.jumpToBottomLabel(0))
        assertEquals("⬇ Jump to Bottom", UnreadDividerPolicy.jumpToBottomLabel(-1))
    }
}
