// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageSearchResult
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class SearchFlowTest {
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

    private fun capturedSends(): List<Pair<TdApi.Function<*>, Client.ResultHandler>> {
        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, atLeastOnce()).send(fnCaptor.capture(), handlerCaptor.capture())
        @Suppress("UNCHECKED_CAST")
        val fns = fnCaptor.allValues as List<TdApi.Function<*>>
        return fns.zip(handlerCaptor.allValues)
    }

    private fun privateChat(
        id: Long,
        title: String,
    ) = TdApi.Chat().apply {
        this.id = id
        this.title = title
        unreadCount = 0
        type =
            TdApi.ChatTypePrivate().apply {
                userId = id
            }
    }

    private fun supergroupChat(
        id: Long,
        title: String,
    ) = TdApi.Chat().apply {
        this.id = id
        this.title = title
        unreadCount = 0
        type =
            TdApi.ChatTypeSupergroup().apply {
                isChannel = false
                supergroupId = id
            }
    }

    @Test
    fun searchContactsResolvesUnloadedUserIdsAndMergesLocalContacts() {
        val m = manager()
        m.setChatsForTesting(
            listOf(
                ChatModel(10L, "Alice Local", "Hey", "12:00", 0, ChatType.DIRECT, "AL"),
                ChatModel(11L, "Alice Group", "Hey", "12:00", 0, ChatType.GROUP, "AG"),
            ),
        )

        var found: List<ChatModel>? = null
        m.searchContacts("alice") { found = it }

        val searchSend = capturedSends().first { it.first is TdApi.SearchContacts }
        assertEquals("alice", (searchSend.first as TdApi.SearchContacts).query)
        searchSend.second.onResult(
            TdApi.Users().apply {
                totalCount = 2
                userIds = longArrayOf(100L, 10L)
            },
        )

        val sendsAfterSearch = capturedSends()
        val getUserIds = sendsAfterSearch.filter { it.first is TdApi.GetUser }.map { (it.first as TdApi.GetUser).userId }
        assertTrue(getUserIds.containsAll(listOf(100L, 10L)))

        val createChatSends = sendsAfterSearch.filter { it.first is TdApi.CreatePrivateChat }
        assertEquals(listOf(100L, 10L), createChatSends.map { (it.first as TdApi.CreatePrivateChat).userId })
        createChatSends.forEach { (fn, handler) ->
            val userId = (fn as TdApi.CreatePrivateChat).userId
            val title = if (userId == 100L) "Alice Remote" else "Alice Local"
            handler.onResult(privateChat(userId, title))
        }

        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertEquals(listOf(100L, 10L), found?.map { it.id })
        assertEquals(listOf("Alice Remote", "Alice Local"), found?.map { it.title })
    }

    @Test
    fun searchContactsTimeoutDeliversPartialAndLocalResults() {
        val m = manager()
        m.setChatsForTesting(
            listOf(ChatModel(20L, "Bob Local", "Hi", "12:00", 0, ChatType.DIRECT, "BL")),
        )

        var callCount = 0
        var found: List<ChatModel>? = null
        m.searchContacts("bob") {
            callCount++
            found = it
        }

        val searchSend = capturedSends().first { it.first is TdApi.SearchContacts }
        searchSend.second.onResult(
            TdApi.Users().apply {
                totalCount = 2
                userIds = longArrayOf(201L, 202L)
            },
        )

        // Resolve only 201L and leave 202L stalled so the 2-second timeout fires.
        val create201 = capturedSends().first { it.first is TdApi.CreatePrivateChat && (it.first as TdApi.CreatePrivateChat).userId == 201L }
        create201.second.onResult(privateChat(201L, "Bob Remote"))

        ShadowLooper.idleMainLooper()
        assertNull(found)

        Thread.sleep(2200)
        ShadowLooper.idleMainLooper()

        assertEquals(1, callCount)
        assertEquals(listOf(201L, 20L), found?.map { it.id })
    }

    @Test
    fun searchContactsErrorReturnsLocalContacts() {
        val m = manager()
        m.setChatsForTesting(
            listOf(ChatModel(30L, "Carol Local", "Hi", "12:00", 0, ChatType.DIRECT, "CL")),
        )

        var found: List<ChatModel>? = null
        m.searchContacts("carol") { found = it }

        val searchSend = capturedSends().first { it.first is TdApi.SearchContacts }
        searchSend.second.onResult(TdApi.Error(500, "Server error"))

        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertEquals(listOf(30L), found?.map { it.id })
    }

    @Test
    fun searchChatsQueriesLocalAndServerAndAwaitsGetChat() {
        val m = manager()
        m.setChatsForTesting(
            listOf(ChatModel(300L, "Project Local", "Notes", "12:00", 0, ChatType.GROUP, "PL")),
        )

        var found: List<ChatModel>? = null
        m.searchChats("project") { found = it }

        val sends = capturedSends()
        val localSearch = sends.first { it.first is TdApi.SearchChats }
        val serverSearch = sends.first { it.first is TdApi.SearchChatsOnServer }
        assertEquals("project", (localSearch.first as TdApi.SearchChats).query)
        assertEquals("project", (serverSearch.first as TdApi.SearchChatsOnServer).query)

        localSearch.second.onResult(
            TdApi.Chats().apply {
                totalCount = 2
                chatIds = longArrayOf(301L, 302L)
            },
        )
        serverSearch.second.onResult(
            TdApi.Chats().apply {
                totalCount = 2
                chatIds = longArrayOf(302L, 303L)
            },
        )

        val getChatSends = capturedSends().filter { it.first is TdApi.GetChat }
        assertEquals(listOf(301L, 302L, 303L), getChatSends.map { (it.first as TdApi.GetChat).chatId })

        // Must wait for GetChat callbacks before emitting results.
        ShadowLooper.idleMainLooper()
        assertNull(found)

        getChatSends.forEach { (fn, handler) ->
            val id = (fn as TdApi.GetChat).chatId
            handler.onResult(supergroupChat(id, "Project $id"))
        }

        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertEquals(listOf(301L, 302L, 303L, 300L), found?.map { it.id })
    }

    @Test
    fun searchChatsTimeoutDeliversPartialAndLocalResults() {
        val m = manager()
        m.setChatsForTesting(
            listOf(ChatModel(400L, "Delta Local", "Notes", "12:00", 0, ChatType.GROUP, "DL")),
        )

        var callCount = 0
        var found: List<ChatModel>? = null
        m.searchChats("delta") {
            callCount++
            found = it
        }

        val sends = capturedSends()
        sends.first { it.first is TdApi.SearchChats }.second.onResult(
            TdApi.Chats().apply {
                totalCount = 1
                chatIds = longArrayOf(401L)
            },
        )
        sends.first { it.first is TdApi.SearchChatsOnServer }.second.onResult(
            TdApi.Chats().apply {
                totalCount = 1
                chatIds = longArrayOf(402L)
            },
        )

        // Answer 401L only; leave 402L stalled.
        val get401 = capturedSends().first { it.first is TdApi.GetChat && (it.first as TdApi.GetChat).chatId == 401L }
        get401.second.onResult(supergroupChat(401L, "Delta Server"))

        ShadowLooper.idleMainLooper()
        assertNull(found)

        Thread.sleep(2200)
        ShadowLooper.idleMainLooper()

        assertEquals(1, callCount)
        assertEquals(listOf(401L, 400L), found?.map { it.id })
    }

    @Test
    fun searchChatsServerErrorStillReturnsLocalSearchAndLocalMatches() {
        val m = manager()
        m.setChatsForTesting(
            listOf(ChatModel(500L, "Echo Local", "Notes", "12:00", 0, ChatType.GROUP, "EL")),
        )

        var found: List<ChatModel>? = null
        m.searchChats("echo") { found = it }

        val sends = capturedSends()
        sends.first { it.first is TdApi.SearchChats }.second.onResult(
            TdApi.Chats().apply {
                totalCount = 1
                chatIds = longArrayOf(501L)
            },
        )
        sends.first { it.first is TdApi.SearchChatsOnServer }.second.onResult(TdApi.Error(500, "offline"))

        val get501 = capturedSends().first { it.first is TdApi.GetChat && (it.first as TdApi.GetChat).chatId == 501L }
        get501.second.onResult(supergroupChat(501L, "Echo Cached"))

        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertEquals(listOf(501L, 500L), found?.map { it.id })
    }

    @Test
    fun searchMessagesUsesNullChatListToIncludeArchivedChats() {
        val m = manager()
        m.setChatsForTesting(
            listOf(ChatModel(600L, "Archived Chat", "Old", "12:00", 0, ChatType.GROUP, "AC", isArchived = true)),
        )

        var results: List<MessageSearchResult>? = null
        m.searchMessages("archive") { _, list, _ -> results = list }

        val searchSend = capturedSends().first { it.first is TdApi.SearchMessages }
        val req = searchSend.first as TdApi.SearchMessages
        assertNull(req.chatList)
        assertEquals("archive", req.query)

        searchSend.second.onResult(
            TdApi.FoundMessages().apply {
                totalCount = 1
                nextOffset = ""
                messages =
                    arrayOf(
                        TdApi.Message().apply {
                            id = 6001L
                            chatId = 600L
                            date = 1700000000
                            content =
                                TdApi.MessageText().apply {
                                    text = TdApi.FormattedText("archived message match", emptyArray())
                                }
                        },
                    )
            },
        )

        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertEquals(1, results?.size)
        assertEquals(600L, results?.first()?.chatId)
        assertEquals("Archived Chat", results?.first()?.chatTitle)
    }

    @Test
    fun getRecentlyOpenedChatsResolvesTdlibChatIds() {
        val m = manager()
        var recent: List<ChatModel>? = null
        m.getRecentlyOpenedChats(limit = 5) { recent = it }

        val recentSend = capturedSends().first { it.first is TdApi.GetRecentlyOpenedChats }
        assertEquals(5, (recentSend.first as TdApi.GetRecentlyOpenedChats).limit)
        recentSend.second.onResult(
            TdApi.Chats().apply {
                totalCount = 2
                chatIds = longArrayOf(701L, 702L)
            },
        )

        val getSends = capturedSends().filter { it.first is TdApi.GetChat }
        assertEquals(listOf(701L, 702L), getSends.map { (it.first as TdApi.GetChat).chatId })
        getSends.forEach { (fn, handler) ->
            val id = (fn as TdApi.GetChat).chatId
            handler.onResult(privateChat(id, if (id == 701L) "Alice Recent" else "Bob Recent"))
        }

        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertEquals(listOf(701L, 702L), recent?.map { it.id })
        assertEquals(listOf("Alice Recent", "Bob Recent"), recent?.map { it.title })
    }

    @Test
    fun getRecentlyOpenedChatsFallsBackToCachedChatsWhenTdClientNull() {
        val m = TelegramManager(mockContext)
        m.setChatsForTesting(
            listOf(
                ChatModel(801L, "Cached One", "Hi", "12:00", 0, ChatType.DIRECT, "CO"),
                ChatModel(802L, "Cached Two", "Hello", "12:01", 0, ChatType.GROUP, "CT"),
            ),
        )

        var recent: List<ChatModel>? = null
        m.getRecentlyOpenedChats(limit = 1) { recent = it }

        assertEquals(listOf(801L), recent?.map { it.id })
    }

    @Test
    fun addRecentlyFoundChatSendsTdlibRequest() {
        val m = manager()
        m.addRecentlyFoundChat(901L)

        val addSend = capturedSends().first { it.first is TdApi.AddRecentlyFoundChat }
        assertEquals(901L, (addSend.first as TdApi.AddRecentlyFoundChat).chatId)
    }
}
