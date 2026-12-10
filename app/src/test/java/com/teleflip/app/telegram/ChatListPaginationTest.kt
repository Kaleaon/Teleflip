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

/**
 * Chat-list pagination + folder survival (Joe-reported Dec 9 2026:
 * scrolling the Personal folder list showed "No chats found" and the
 * deep chats never loaded). Two mechanisms: (1) addOrUpdateChat rebuilt
 * the model without folderName/isArchived, so every refresh un-filed
 * the chat from its folder and un-archived it; (2) loadMoreChats had no
 * in-flight guard, ignored the Chats totalCount, and never retried a
 * short page, so the tail stalled once TDLib was still loading from
 * its database. Drives the real [TelegramManager] with a mocked
 * context and a mocked TDLib client. Run via recompile-tests.sh +
 * run-one-suite.sh (joint app+test compile; needs Mockito + the
 * mockable android jar).
 */
class ChatListPaginationTest {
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

    private fun model(
        id: Long,
        folderName: String = "",
        isArchived: Boolean = false,
    ) = ChatModel(
        id = id,
        title = "Chat $id",
        lastMessage = "",
        time = "",
        unreadCount = 0,
        chatType = ChatType.DIRECT,
        avatarLetters = "C",
        folderName = folderName,
        isArchived = isArchived,
    )

    private fun privateChat(id: Long) =
        TdApi.Chat().apply {
            this.id = id
            title = "Chat $id"
            unreadCount = 0
            type = TdApi.ChatTypePrivate().apply { userId = id }
        }

    private fun capturedFunctions(): List<TdApi.Function<*>> {
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())
        @Suppress("UNCHECKED_CAST")
        return captor.allValues as List<TdApi.Function<*>>
    }

    @Test
    fun folderNameSurvivesChatRefresh() {
        val m = manager()
        m.setChatsForTesting(listOf(model(101L, folderName = "Personal")))
        m.onResult(privateChat(101L))
        Thread.sleep(300)
        val refreshed = m.chats.value.find { it.id == 101L }
        assertEquals("Personal", refreshed?.folderName)
    }

    @Test
    fun archivedStateSurvivesChatRefresh() {
        val m = manager()
        m.setChatsForTesting(listOf(model(102L, isArchived = true)))
        m.onResult(privateChat(102L))
        Thread.sleep(300)
        val refreshed = m.chats.value.find { it.id == 102L }
        assertTrue(refreshed?.isArchived == true)
    }

    @Test
    fun loadMoreChatsDedupesInFlightRequests() {
        val m = manager()
        m.loadMoreChats()
        m.loadMoreChats()
        assertEquals(1, capturedFunctions().filterIsInstance<TdApi.GetChats>().size)
    }

    @Test
    fun shortChatsPageChainsFollowUpLoad() {
        val m = manager()
        m.setChatsForTesting(listOf(model(1L), model(2L)))
        m.loadMoreChats()
        // TDLib answers short of the known total: 2 ids, total 5.
        m.onResult(
            TdApi.Chats().apply {
                totalCount = 5
                chatIds = longArrayOf(1L, 2L)
            },
        )
        assertEquals(5, m.knownChatListTotal)
        Thread.sleep(1400)
        assertTrue(capturedFunctions().filterIsInstance<TdApi.GetChats>().size >= 2)
    }

    @Test
    fun chatsErrorClearsInFlightSoPaginationRetries() {
        val m = manager()
        m.loadMoreChats()
        m.onResult(TdApi.Error(500, "boom"))
        m.loadMoreChats()
        assertEquals(2, capturedFunctions().filterIsInstance<TdApi.GetChats>().size)
    }
}
