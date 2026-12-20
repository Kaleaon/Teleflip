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
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class LoadStateFlowsTest {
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
        `when`(mockEditor.putStringSet(anyString(), any())).thenAnswer {
            @Suppress("UNCHECKED_CAST")
            prefStorage[it.getArgument(0)] = (it.getArgument(1) as? Set<String>)?.toSet() ?: emptySet<String>()
            mockEditor
        }
        `when`(mockPrefs.getStringSet(anyString(), any())).thenAnswer {
            @Suppress("UNCHECKED_CAST")
            (prefStorage[it.getArgument(0)] as? Set<String>) ?: (it.getArgument(1) as? Set<String>)
        }
        `when`(mockPrefs.getString(anyString(), any())).thenAnswer {
            (prefStorage[it.getArgument(0)] as? String) ?: (it.getArgument(1) as? String)
        }
        `when`(mockEditor.remove(anyString())).thenAnswer {
            prefStorage.remove(it.getArgument(0))
            mockEditor
        }
    }

    private fun manager() = TelegramManager(mockContext).also { it.setTdClientForTesting(mockClient) }

    private fun capturedSends(): List<Pair<TdApi.Function<*>, Client.ResultHandler?>> {
        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, atLeastOnce()).send(fnCaptor.capture(), handlerCaptor.capture())
        @Suppress("UNCHECKED_CAST")
        val fns = fnCaptor.allValues as List<TdApi.Function<*>>
        return fns.zip(handlerCaptor.allValues)
    }

    private fun invokeClearAccountScopedState(manager: TelegramManager) {
        val method = TelegramManager::class.java.getDeclaredMethod("clearAccountScopedState")
        method.isAccessible = true
        method.invoke(manager)
    }

    private fun textMessage(
        chatId: Long,
        messageId: Long,
        text: String = "Hello",
    ) = TdApi.Message().apply {
        this.id = messageId
        this.chatId = chatId
        this.date = 1_700_000_000
        this.isOutgoing = false
        this.senderId = TdApi.MessageSenderUser(10L)
        this.content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
    }

    @Test
    fun chatListLoadStateTransitionsToLoadedOnZeroTotalCount() {
        val m = manager()
        assertEquals(LoadState.IDLE, m.chatListLoadState.value)

        m.loadChats(100)
        assertEquals(LoadState.LOADING, m.chatListLoadState.value)

        m.onResult(
            TdApi.Chats().apply {
                totalCount = 0
                chatIds = LongArray(0)
            },
        )
        assertEquals(LoadState.LOADED, m.chatListLoadState.value)
        assertEquals(0, m.knownChatListTotal)
    }

    @Test
    fun chatListLoadStateTransitionsToErrorAndRecoversOnRetry() {
        val m = manager()
        m.loadChats(30)
        assertEquals(LoadState.LOADING, m.chatListLoadState.value)

        m.onResult(TdApi.Error(500, "network failure"))
        assertEquals(LoadState.ERROR, m.chatListLoadState.value)

        m.loadChats(30)
        assertEquals(LoadState.LOADING, m.chatListLoadState.value)

        m.onResult(
            TdApi.Chats().apply {
                totalCount = 0
                chatIds = LongArray(0)
            },
        )
        assertEquals(LoadState.LOADED, m.chatListLoadState.value)
    }

    @Test
    fun unrelatedTdErrorDoesNotClobberLoadedChatListState() {
        val m = manager()
        m.loadChats(30)
        m.onResult(
            TdApi.Chats().apply {
                totalCount = 0
                chatIds = LongArray(0)
            },
        )
        assertEquals(LoadState.LOADED, m.chatListLoadState.value)

        m.onResult(TdApi.Error(400, "MESSAGE_NOT_MODIFIED"))
        assertEquals(LoadState.LOADED, m.chatListLoadState.value)
    }

    @Test
    fun emptyMessagesResultTransitionsChatLoadStateToLoaded() {
        val m = manager()
        val chatId = 501L
        assertEquals(LoadState.IDLE, m.messageLoadStateFor(chatId))

        m.loadMessages(chatId)
        assertEquals(LoadState.LOADING, m.messageLoadStateFor(chatId))

        val (_, handler) = capturedSends().last { it.first is TdApi.GetChatHistory }
        handler!!.onResult(TdApi.Messages(0, emptyArray()))

        assertEquals(LoadState.LOADED, m.messageLoadStateFor(chatId))
    }

    @Test
    fun nonEmptyMessagesResultPopulatesMessagesAndMarksLoaded() {
        val m = manager()
        val chatId = 502L

        m.loadMessages(chatId)
        assertEquals(LoadState.LOADING, m.messageLoadStateFor(chatId))

        val (_, handler) = capturedSends().last { it.first is TdApi.GetChatHistory }
        handler!!.onResult(TdApi.Messages(1, arrayOf(textMessage(chatId, 11L, "First"))))

        assertEquals(LoadState.LOADED, m.messageLoadStateFor(chatId))
        assertEquals(1, m.messages.value[chatId]?.size)
    }

    @Test
    fun forumTopicLoadStatesAreTrackedIndependentlyPerTopic() {
        val m = manager()
        val forumChatId = 600L
        val topicA = 101L
        val topicB = 202L
        m.setChatsForTesting(
            listOf(
                ChatModel(
                    id = forumChatId,
                    title = "Forum",
                    lastMessage = "",
                    time = "",
                    unreadCount = 0,
                    chatType = ChatType.GROUP,
                    avatarLetters = "F",
                    isForum = true,
                    activeTopicId = topicA,
                ),
            ),
        )

        m.loadMessages(forumChatId)
        assertEquals(LoadState.LOADING, m.messageLoadStateFor(forumChatId, topicA))
        assertEquals(LoadState.IDLE, m.messageLoadStateFor(forumChatId, topicB))
        assertEquals(LoadState.IDLE, m.messageLoadStateFor(forumChatId, 0L))

        val (fn, handler) = capturedSends().last { it.first is TdApi.GetForumTopicHistory }
        assertEquals(topicA.toInt(), (fn as TdApi.GetForumTopicHistory).forumTopicId)
        handler!!.onResult(TdApi.Messages(0, emptyArray()))

        assertEquals(LoadState.LOADED, m.messageLoadStateFor(forumChatId, topicA))
        assertEquals(LoadState.IDLE, m.messageLoadStateFor(forumChatId, topicB))
    }

    @Test
    fun messageHistoryErrorTransitionsToErrorAndRecoversOnRetry() {
        val m = manager()
        val chatId = 700L

        m.loadMessages(chatId)
        assertEquals(LoadState.LOADING, m.messageLoadStateFor(chatId))

        val (_, firstHandler) = capturedSends().last { it.first is TdApi.GetChatHistory }
        firstHandler!!.onResult(TdApi.Error(500, "timeout"))
        assertEquals(LoadState.ERROR, m.messageLoadStateFor(chatId))

        m.loadMessages(chatId)
        assertEquals(LoadState.LOADING, m.messageLoadStateFor(chatId))

        val (_, retryHandler) = capturedSends().last { it.first is TdApi.GetChatHistory }
        retryHandler!!.onResult(TdApi.Messages(0, emptyArray()))
        assertEquals(LoadState.LOADED, m.messageLoadStateFor(chatId))
    }

    @Test
    fun clearAccountScopedStateResetsChatAndMessageLoadStates() {
        val m = manager()
        val chatId = 800L

        m.loadChats(30)
        m.onResult(
            TdApi.Chats().apply {
                totalCount = 0
                chatIds = LongArray(0)
            },
        )
        m.loadMessages(chatId)
        val (_, handler) = capturedSends().last { it.first is TdApi.GetChatHistory }
        handler!!.onResult(TdApi.Messages(0, emptyArray()))

        assertEquals(LoadState.LOADED, m.chatListLoadState.value)
        assertEquals(LoadState.LOADED, m.messageLoadStateFor(chatId))

        invokeClearAccountScopedState(m)

        assertEquals(LoadState.IDLE, m.chatListLoadState.value)
        assertEquals(-1, m.knownChatListTotal)
        assertTrue(m.messageLoadStates.value.isEmpty())
        assertEquals(LoadState.IDLE, m.messageLoadStateFor(chatId))
    }
}
