package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdapterDiffUtilTest {
    @Test
    fun testChatDiffCallback() {
        val callback = ChatDiffCallback()

        val chat1 =
            ChatModel(
                id = 100L,
                title = "Test Chat",
                lastMessage = "Hello",
                time = "10:00",
                unreadCount = 2,
                chatType = ChatType.DIRECT,
                avatarLetters = "TC",
            )

        val chat1Same = chat1.copy()

        val chat1Modified = chat1.copy(unreadCount = 0, lastMessage = "Hello World")

        val chat2 =
            ChatModel(
                id = 200L,
                title = "Other Chat",
                lastMessage = "Hi",
                time = "10:05",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "OC",
            )

        assertTrue("Same ID items should return true for areItemsTheSame", callback.areItemsTheSame(chat1, chat1Modified))
        assertFalse("Different ID items should return false for areItemsTheSame", callback.areItemsTheSame(chat1, chat2))

        assertTrue("Identical content should return true for areContentsTheSame", callback.areContentsTheSame(chat1, chat1Same))
        assertFalse("Modified content should return false for areContentsTheSame", callback.areContentsTheSame(chat1, chat1Modified))
    }

    @Test
    fun testMessageDiffCallback() {
        val callback = MessageDiffCallback()

        val msg1 =
            MessageModel(
                id = 1L,
                chatId = 100L,
                senderName = "Alice",
                text = "Hey there",
                time = "10:00",
                isOutbound = false,
                status = MessageStatus.READ,
            )

        val msg1Same = msg1.copy()

        val msg1Modified = msg1.copy(status = MessageStatus.READ, text = "Hey there (edited)")

        val msg2 =
            MessageModel(
                id = 2L,
                chatId = 100L,
                senderName = "You",
                text = "General Kenobi",
                time = "10:01",
                isOutbound = true,
                status = MessageStatus.SENT,
            )

        assertTrue("Same ID items should return true for areItemsTheSame", callback.areItemsTheSame(msg1, msg1Modified))
        assertFalse("Different ID items should return false for areItemsTheSame", callback.areItemsTheSame(msg1, msg2))

        assertTrue("Identical content should return true for areContentsTheSame", callback.areContentsTheSame(msg1, msg1Same))
        assertFalse("Modified content should return false for areContentsTheSame", callback.areContentsTheSame(msg1, msg1Modified))
    }

    @Test
    fun testChatDiffCallbackPayloadsForFrequentUpdates() {
        val callback = ChatDiffCallback()
        val base =
            ChatModel(
                id = 100L,
                title = "Test Chat",
                lastMessage = "Hello",
                time = "10:00",
                unreadCount = 2,
                chatType = ChatType.DIRECT,
                avatarLetters = "TC",
            )

        assertEquals(
            ChatDiffCallback.PAYLOAD_PREVIEW,
            callback.getChangePayload(base, base.copy(lastMessage = "New text")),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_PREVIEW,
            callback.getChangePayload(base, base.copy(draftText = "Typing...")),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_PREVIEW,
            callback.getChangePayload(base, base.copy(activeChatAction = "typing...")),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_TIME,
            callback.getChangePayload(base, base.copy(time = "10:01")),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_UNREAD,
            callback.getChangePayload(base, base.copy(unreadCount = 3)),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_UNREAD,
            callback.getChangePayload(base, base.copy(isMarkedUnread = true)),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_TIME or ChatDiffCallback.PAYLOAD_UNREAD,
            callback.getChangePayload(base, base.copy(unreadMentionCount = 1)),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_PREVIEW or ChatDiffCallback.PAYLOAD_TIME or ChatDiffCallback.PAYLOAD_UNREAD,
            callback.getChangePayload(base, base.copy(lastMessage = "Ping", time = "10:02", unreadCount = 5, order = 99L)),
        )
        assertEquals(
            ChatDiffCallback.PAYLOAD_NO_VISUAL_CHANGE,
            callback.getChangePayload(base, base.copy(order = 123L, lastMessageDate = 456L, lastMessageId = 789L)),
        )
    }

    @Test
    fun testChatDiffCallbackReturnsNullWhenFullRebindNeeded() {
        val callback = ChatDiffCallback()
        val base =
            ChatModel(
                id = 100L,
                title = "Test Chat",
                lastMessage = "Hello",
                time = "10:00",
                unreadCount = 2,
                chatType = ChatType.DIRECT,
                avatarLetters = "TC",
            )

        assertNull(callback.getChangePayload(base, base.copy(title = "Renamed")))
        assertNull(callback.getChangePayload(base, base.copy(isMuted = true)))
        assertNull(callback.getChangePayload(base, base.copy(isPinned = true)))
        assertNull(callback.getChangePayload(base, base.withSecondaryMetadata { it.copy(isVerified = true) }))
        assertNull(callback.getChangePayload(base, base.copy(lastMessage = "New", avatarPath = "/tmp/a.jpg")))
    }
}
