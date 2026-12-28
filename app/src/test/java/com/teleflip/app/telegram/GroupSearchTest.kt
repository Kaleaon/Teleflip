// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.SearchErrorReason
import com.teleflip.app.model.SearchOutcome
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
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

/**
 * Public-group search + join (Joe-requested Dec 9 2026: "properly
 * search for groups ... so it works fully"). Before this, search only
 * covered the user's own chats ([TelegramManager.searchChats]); there
 * was no SearchPublicChats call anywhere, so a group Joe was not in
 * could not be found, and no plain JoinChat path existed at all.
 * Drives the real [TelegramManager] with a mocked context and a mocked
 * TDLib client; Main-dispatched callbacks are flushed with
 * [ShadowLooper.idleMainLooper], like MessageSearchTest.
 */
@RunWith(RobolectricTestRunner::class)
class GroupSearchTest {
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
    fun searchPublicChatsSendsSearchPublicChats() {
        val m = manager()
        m.searchPublicChats("dumbphones") {}
        val sent = capturedSends().filter { it.first is TdApi.SearchPublicChats }
        assertEquals(1, sent.size)
        assertEquals("dumbphones", (sent.first().first as TdApi.SearchPublicChats).query)
    }

    @Test
    fun searchPublicChatsReturnsFoundGroups() {
        val m = manager()
        var outcome: SearchOutcome<ChatModel>? = null
        m.searchPublicChats("dumbphones") { outcome = it }

        val searchSend = capturedSends().first { it.first is TdApi.SearchPublicChats }
        searchSend.second.onResult(
            TdApi.Chats().apply {
                totalCount = 2
                chatIds = longArrayOf(201L, 202L)
            },
        )
        // Each hit is resolved with GetChat; answer both.
        capturedSends().filter { it.first is TdApi.GetChat }.forEach { (fn, handler) ->
            val id = (fn as TdApi.GetChat).chatId
            handler.onResult(supergroupChat(id, if (id == 201L) "Dumbphones" else "Flip Phones"))
        }
        ShadowLooper.idleMainLooper()
        Thread.sleep(300)
        ShadowLooper.idleMainLooper()

        assertTrue(outcome is SearchOutcome.Success)
        assertEquals(2, outcome?.items?.size)
        assertEquals(listOf("Dumbphones", "Flip Phones"), outcome?.items?.map { it.title })
    }

    @Test
    fun searchPublicChatsErrorReturnsFailureOutcome() {
        val m = manager()
        var outcome: SearchOutcome<ChatModel>? = null
        m.searchPublicChats("dumbphones") { outcome = it }

        val searchSend = capturedSends().first { it.first is TdApi.SearchPublicChats }
        searchSend.second.onResult(TdApi.Error(503, "Network unreachable"))
        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertTrue(outcome is SearchOutcome.Failure)
        assertEquals(SearchErrorReason.NETWORK_UNAVAILABLE, (outcome as SearchOutcome.Failure).error)
    }

    @Test
    fun searchPublicChatsEmptyQueryReturnsEmptyWithoutSending() {
        val m = manager()
        var outcome: SearchOutcome<ChatModel>? = null
        m.searchPublicChats("   ") { outcome = it }
        assertTrue(outcome is SearchOutcome.Success)
        assertEquals(emptyList<ChatModel>(), outcome?.items)
        org.mockito.Mockito.verifyNoInteractions(mockClient)
    }

    @Test
    fun joinChatSendsJoinChat() {
        var sentFn: TdApi.Function<*>? = null
        val features =
            TelegramFeatures { fn, handler ->
                sentFn = fn
                handler(TdApi.ChatJoinResultSuccess())
            }
        var joined: Result<TdApi.ChatJoinResult>? = null
        features.joinChat(777L) { joined = it }
        assertTrue(sentFn is TdApi.JoinChat)
        assertEquals(777L, (sentFn as TdApi.JoinChat).chatId)
        assertTrue(joined?.isSuccess == true)
    }

    @Test
    fun searchPublicChatsUsesCachedChatsAndSkipsGetChatRpcs() {
        val m = manager()
        m.setChatsForTesting(
            listOf(
                ChatModel(301L, "Cached Public", "Welcome", "12:00", 0, com.teleflip.app.model.ChatType.GROUP, "CP"),
            ),
        )

        var outcome: SearchOutcome<ChatModel>? = null
        m.searchPublicChats("public") { outcome = it }

        val searchSend = capturedSends().first { it.first is TdApi.SearchPublicChats }
        searchSend.second.onResult(
            TdApi.Chats().apply {
                totalCount = 2
                chatIds = longArrayOf(301L, 302L)
            },
        )

        val getChatSends = capturedSends().filter { it.first is TdApi.GetChat }
        assertEquals("Only uncached public chat ID should trigger GetChat", listOf(302L), getChatSends.map { (it.first as TdApi.GetChat).chatId })
        getChatSends.first().second.onResult(supergroupChat(302L, "Fetched Public"))

        ShadowLooper.idleMainLooper()
        Thread.sleep(150)
        ShadowLooper.idleMainLooper()

        assertTrue(outcome is SearchOutcome.Success)
        assertEquals(listOf(301L, 302L), outcome?.items?.map { it.id })
        assertEquals(listOf("Cached Public", "Fetched Public"), outcome?.items?.map { it.title })
    }

    @Test
    fun searchPublicChatsCapsIdsAtMaxSearchResultsAndBoundsConcurrency() {
        val m = manager()
        val returnedIds = (1L..65L).toList()
        val fetchedIds = mutableListOf<Long>()
        var active = 0
        var maxActive = 0

        org.mockito.Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.SearchPublicChats ->
                    handler.onResult(
                        TdApi.Chats().apply {
                            totalCount = returnedIds.size
                            chatIds = returnedIds.toLongArray()
                        },
                    )
                is TdApi.GetChat -> {
                    synchronized(fetchedIds) {
                        active++
                        if (active > maxActive) maxActive = active
                        fetchedIds.add(fn.chatId)
                        active--
                    }
                    handler.onResult(supergroupChat(fn.chatId, "Public ${fn.chatId}"))
                }
            }
            null
        }.`when`(mockClient).send(any(), any())

        var outcome: SearchOutcome<ChatModel>? = null
        m.searchPublicChats("many") { outcome = it }

        ShadowLooper.idleMainLooper()
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()

        assertEquals("searchPublicChats must cap resolution at 50 IDs", 50, fetchedIds.size)
        assertTrue("Concurrency must stay within 6 permits", maxActive <= 6)
        assertTrue(outcome is SearchOutcome.Success)
        assertEquals(50, outcome?.items?.size)
    }
}
