// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * Notification-dismissal wiring (Joe-reported 1.0.7 bug (e), Dec 3
 * 2026): tapping a notification doesn't clear it — Joe has to go
 * back and manually clear notifications after opening the chat.
 * Drives the real [TelegramManager] with a mocked context and a
 * mocked TDLib client. The pure decision lives in ChatNotificationGate
 * (own tests); this suite pins the manager half: the open-chat id is
 * tracked by openChat/closeChat, and an incoming message for the open
 * chat never reaches the notification path (no GetChat lookup is even
 * started for it), while the message itself is still appended.
 * Run via recompile-tests.sh + run-one-suite.sh (joint app+test
 * compile; needs Mockito + the mockable android jar).
 */
class ChatNotificationDismissalTest {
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
        `when`(mockEditor.putBoolean(anyString(), anyBoolean())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockPrefs.getString(anyString(), any())).thenAnswer {
            (prefStorage[it.getArgument(0)] as? String) ?: (it.getArgument(1) as? String)
        }
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenAnswer {
            (prefStorage[it.getArgument(0)] as? Boolean) ?: (it.getArgument(1) as? Boolean ?: false)
        }
    }

    private fun manager() = TelegramManager(mockContext).also { it.setTdClientForTesting(mockClient) }

    private fun inboundMessage(
        id: Long,
        chatId: Long,
    ) = TdApi.Message().apply {
        this.id = id
        this.chatId = chatId
        isOutgoing = false
        date = 1000000
        content = TdApi.MessageText().apply { text = TdApi.FormattedText("hello", emptyArray()) }
    }

    private fun capturedFunctions(): List<TdApi.Function<*>> {
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())
        @Suppress("UNCHECKED_CAST")
        return captor.allValues as List<TdApi.Function<*>>
    }

    @Test
    fun openChatTracksOpenChatId() {
        val m = manager()

        m.openChat(101L)

        assertEquals(101L, m.getOpenChatIdForTesting())
        assertTrue(capturedFunctions().filterIsInstance<TdApi.OpenChat>().any { it.chatId == 101L })
    }

    @Test
    fun closeChatClearsOnlyMatchingChat() {
        val m = manager()
        m.openChat(101L)

        m.closeChat(202L)
        assertEquals(101L, m.getOpenChatIdForTesting())

        m.closeChat(101L)
        assertEquals(0L, m.getOpenChatIdForTesting())
    }

    @Test
    fun incomingMessageForOpenChatSkipsNotificationLookup() {
        val m = manager()
        m.backgroundPushEnabled = true
        m.openChat(101L)

        // Unknown chat: without the gate this would start a GetChat
        // lookup whose callback posts the notification.
        m.onResult(TdApi.UpdateNewMessage(inboundMessage(11L, 101L)))

        // The message itself is still appended — the gate suppresses
        // only the notification, never the message.
        assertEquals(listOf(11L), m.messages.value[101L]?.map { it.id })
        assertTrue(capturedFunctions().filterIsInstance<TdApi.GetChat>().none { it.chatId == 101L })
    }

    @Test
    fun incomingMessageForUnopenedChatStillLooksUp() {
        val m = manager()
        m.backgroundPushEnabled = true

        m.onResult(TdApi.UpdateNewMessage(inboundMessage(11L, 101L)))

        assertEquals(listOf(11L), m.messages.value[101L]?.map { it.id })
        assertTrue(capturedFunctions().filterIsInstance<TdApi.GetChat>().any { it.chatId == 101L })
    }

    @Test
    fun incomingMessageForOpenChatStillAppends() {
        val m = manager()
        m.backgroundPushEnabled = true
        m.setChatsForTesting(
            listOf(ChatModel(101L, "Group", "Hi", "10:00", 0, ChatType.GROUP, "G")),
        )
        m.openChat(101L)

        m.onResult(TdApi.UpdateNewMessage(inboundMessage(11L, 101L)))

        assertEquals(listOf(11L), m.messages.value[101L]?.map { it.id })
        verify(mockClient, never()).send(any(TdApi.GetChat::class.java), any())
    }
}
