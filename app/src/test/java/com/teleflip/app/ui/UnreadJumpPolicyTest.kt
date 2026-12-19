// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnreadJumpPolicyTest {
    private fun chat(
        id: Long,
        unreadCount: Int = 0,
        isMarkedUnread: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "Msg",
            time = "10:00",
            unreadCount = unreadCount,
            chatType = ChatType.DIRECT,
            avatarLetters = "C",
            isMarkedUnread = isMarkedUnread,
        )

    @Test
    fun returnsNullForEmptyListOrNoUnreadChats() {
        assertNull(UnreadJumpPolicy.findNextUnreadIndex(emptyList(), -1))
        assertNull(UnreadJumpPolicy.findNextUnreadIndex(listOf(chat(1), chat(2)), 0))
    }

    @Test
    fun jumpsForwardAndWrapsToFirstUnread() {
        val chats =
            listOf(
                chat(1, unreadCount = 0),
                chat(2, unreadCount = 3),
                chat(3, unreadCount = 0),
                chat(4, isMarkedUnread = true),
                chat(5, unreadCount = 0),
            )
        assertEquals(1, UnreadJumpPolicy.findNextUnreadIndex(chats, -1))
        assertEquals(1, UnreadJumpPolicy.findNextUnreadIndex(chats, 0))
        assertEquals(3, UnreadJumpPolicy.findNextUnreadIndex(chats, 1))
        assertEquals(3, UnreadJumpPolicy.findNextUnreadIndex(chats, 2))
        assertEquals(1, UnreadJumpPolicy.findNextUnreadIndex(chats, 3))
        assertEquals(1, UnreadJumpPolicy.findNextUnreadIndex(chats, 4))
    }

    @Test
    fun singleUnreadChatWrapsToItself() {
        val chats = listOf(chat(1, unreadCount = 0), chat(2, unreadCount = 1))
        assertEquals(1, UnreadJumpPolicy.findNextUnreadIndex(chats, 1))
    }
}
