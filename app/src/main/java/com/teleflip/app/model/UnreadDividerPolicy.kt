// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Unread-boundary policy for the message list, parallel to
 * DateDividerPolicy. Renders an in-row, non-focusable
 * "Unread Messages" divider above the first unread incoming
 * message so adapter indices, D-pad focus order, and scroll
 * anchors never shift. Pure and dependency-free for plain JUnit.
 */
object UnreadDividerPolicy {
    const val DIVIDER_LABEL: String = "Unread Messages"

    /**
     * True when opening a chat should anchor on the first unread
     * incoming message rather than the newest message. Disabled when
     * jumping to a specific [targetMessageId] or viewing a single
     * forum topic ([activeTopicId] != 0L), because chat-wide
     * [lastReadInboxMessageId] must not jump across forum topics.
     */
    fun shouldAnchorToUnread(
        unreadCount: Int,
        lastReadInboxMessageId: Long,
        targetMessageId: Long?,
        activeTopicId: Long = 0L,
    ): Boolean =
        targetMessageId == null &&
            activeTopicId == 0L &&
            unreadCount > 0 &&
            lastReadInboxMessageId > 0L

    /**
     * Index of the first incoming message strictly newer than
     * [lastReadInboxMessageId], or -1 when there is no unread
     * anchor or no matching incoming message in [messages].
     */
    fun firstUnreadIndex(
        messages: List<MessageModel>,
        lastReadInboxMessageId: Long,
        unreadCount: Int,
    ): Int {
        if (unreadCount <= 0 || lastReadInboxMessageId <= 0L || messages.isEmpty()) {
            return -1
        }
        return messages.indexOfFirst { !it.isOutbound && it.id > lastReadInboxMessageId }
    }

    /**
     * True when [messages] reaches back to or before
     * [lastReadInboxMessageId], so [firstUnreadIndex] identifies the
     * true first unread message rather than an arbitrary message in a
     * newer cached tail.
     */
    fun hasLoadedUnreadBoundary(
        messages: List<MessageModel>,
        lastReadInboxMessageId: Long,
    ): Boolean =
        lastReadInboxMessageId > 0L &&
            messages.isNotEmpty() &&
            messages.first().id <= lastReadInboxMessageId

    /**
     * Divider label for [position] in [messages] given the opening
     * session snapshot ([sessionLastReadInboxMessageId],
     * [sessionUnreadCount]), or null when no unread divider should
     * appear on that row.
     */
    fun dividerLabel(
        messages: List<MessageModel>,
        position: Int,
        sessionLastReadInboxMessageId: Long,
        sessionUnreadCount: Int,
    ): String? {
        if (position !in messages.indices) return null
        val firstUnreadPos = firstUnreadIndex(messages, sessionLastReadInboxMessageId, sessionUnreadCount)
        return if (firstUnreadPos == position) DIVIDER_LABEL else null
    }

    /**
     * Label for the floating Jump-to-Bottom button while scrolled
     * above the latest message.
     */
    fun jumpToBottomLabel(unreadCount: Int): String = if (unreadCount > 0) "⬇ $unreadCount unread" else "⬇ Jump to Bottom"
}
