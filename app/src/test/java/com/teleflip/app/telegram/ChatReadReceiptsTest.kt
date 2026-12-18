// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * Read-receipt wiring (Joe-reported 1.0.7 bug (d), Dec 3 2026): the app
 * marked messages as read when Joe did not have Telegram open anywhere.
 * Drives the real [TelegramManager] with a mocked context and a mocked
 * TDLib client, capturing the `ViewMessages` requests it sends: the
 * automatic paths must NOT force-read (TDLib then marks read only
 * while the chat is actually open), while the explicit "Mark as Read"
 * menu action on a closed chat must still force-read. Run via
 * recompile-tests.sh + run-one-suite.sh (joint app+test compile;
 * needs Mockito + the mockable android jar).
 */
class ChatReadReceiptsTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client
    private val prefStorage = mutableMapOf<String, Any>()

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)
        mockClient = mock(Client::class.java)
        prefStorage.clear()

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockEditor.putString(anyString(), anyString())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockEditor.putLong(anyString(), anyLong())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockPrefs.getString(anyString(), any())).thenAnswer {
            (prefStorage[it.getArgument(0)] as? String) ?: (it.getArgument(1) as? String)
        }
    }

    private fun manager() = TelegramManager(mockContext).also { it.setTdClientForTesting(mockClient) }

    private fun capturedViewMessages(): List<TdApi.ViewMessages> {
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())
        return captor.allValues.filterIsInstance<TdApi.ViewMessages>()
    }

    @Test
    fun automaticMarkReadDoesNotForceRead() {
        val m = manager()

        m.markMessagesAsRead(101L, longArrayOf(11L, 12L))

        val sent = capturedViewMessages()
        assertEquals(1, sent.size)
        val request = sent.first()
        assertEquals(101L, request.chatId)
        assertArrayEquals(longArrayOf(11L, 12L), request.messageIds)
        // TDLib marks read only while the chat is open; a backgrounded
        // conversation must not force it.
        assertFalse(request.forceRead)
    }

    @Test
    fun emptyMarkReadSendsNothing() {
        val m = manager()

        m.markMessagesAsRead(101L, longArrayOf())

        verify(mockClient, never()).send(any(TdApi.Function::class.java), any())
    }

    @Test
    fun explicitMarkChatAsReadForcesRead() {
        val m = manager()
        val chat = ChatModel(101L, "Group", "Hi", "10:00", 0, ChatType.GROUP, "G")
        m.setChatsForTesting(listOf(chat))
        m.setMessagesForTesting(
            mapOf(
                101L to
                    listOf(
                        MessageModel(11L, 101L, "Alice", "One", "10:01", false, MessageStatus.READ),
                        MessageModel(12L, 101L, "Me", "Two", "10:02", true, MessageStatus.READ),
                        MessageModel(13L, 101L, "Bob", "Three", "10:03", false, MessageStatus.READ),
                    ),
            ),
        )

        // The explicit "Mark as Read" menu action on a closed chat.
        m.markChatAsRead(101L)

        val sent = capturedViewMessages()
        assertEquals(1, sent.size)
        val request = sent.first()
        assertEquals(101L, request.chatId)
        // Only inbound messages are marked; the outbound one is skipped.
        assertArrayEquals(longArrayOf(11L, 13L), request.messageIds)
        assertTrue(request.forceRead)
        // The local unread count is cleared too.
        assertEquals(
            0,
            m.chats.value
                .first { it.id == 101L }
                .unreadCount,
        )
    }

    @Test
    fun markChatAsReadUsesLastMessageIdWhenNoMessagesCachedAndClearsManualUnreadMark() {
        val m = manager()
        val closedChat =
            ChatModel(
                id = 202L,
                title = "Closed Group",
                lastMessage = "New update",
                time = "11:00",
                unreadCount = 4,
                chatType = ChatType.GROUP,
                avatarLetters = "CG",
                isMarkedUnread = true,
                lastMessageId = 9001L,
            )
        m.setChatsForTesting(listOf(closedChat))

        m.markChatAsRead(202L)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val viewReq = captor.allValues.filterIsInstance<TdApi.ViewMessages>().single()
        assertEquals(202L, viewReq.chatId)
        assertArrayEquals(longArrayOf(9001L), viewReq.messageIds)
        assertTrue(viewReq.forceRead)

        val toggleReq = captor.allValues.filterIsInstance<TdApi.ToggleChatIsMarkedAsUnread>().single()
        assertEquals(202L, toggleReq.chatId)
        assertFalse(toggleReq.isMarkedAsUnread)

        val updated = m.chats.value.first { it.id == 202L }
        assertEquals(0, updated.unreadCount)
        assertFalse(updated.isMarkedUnread)
    }

    @Test
    fun markChatsAsReadClearsMultipleChatsAndDeduplicatesIds() {
        val m = manager()
        val c1 = ChatModel(301L, "A", "Hi", "10:00", 2, ChatType.DIRECT, "A", lastMessageId = 501L)
        val c2 = ChatModel(302L, "B", "Yo", "10:01", 0, ChatType.GROUP, "B", isMarkedUnread = true, lastMessageId = 502L)
        m.setChatsForTesting(listOf(c1, c2))

        val cleared = m.markChatsAsRead(listOf(301L, 302L, 301L))
        assertEquals(2, cleared)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val viewReqs = captor.allValues.filterIsInstance<TdApi.ViewMessages>()
        assertEquals(1, viewReqs.size)
        assertEquals(301L, viewReqs[0].chatId)
        assertArrayEquals(longArrayOf(501L), viewReqs[0].messageIds)
        assertTrue(viewReqs[0].forceRead)

        val toggleReqs = captor.allValues.filterIsInstance<TdApi.ToggleChatIsMarkedAsUnread>()
        assertEquals(1, toggleReqs.size)
        assertEquals(302L, toggleReqs[0].chatId)
        assertFalse(toggleReqs[0].isMarkedAsUnread)

        val after1 = m.chats.value.first { it.id == 301L }
        val after2 = m.chats.value.first { it.id == 302L }
        assertEquals(0, after1.unreadCount)
        assertFalse(after1.isMarkedUnread)
        assertEquals(0, after2.unreadCount)
        assertFalse(after2.isMarkedUnread)
    }
}
