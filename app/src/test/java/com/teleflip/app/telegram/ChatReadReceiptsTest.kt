// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun markChatsAsReadClearsMultipleChatsAndDeduplicatesIds() {
        val m = manager()
        val scheduler = TestCoroutineScheduler()
        val testDispatcher = StandardTestDispatcher(scheduler)
        m.setChatOpsIoDispatcherForTesting(testDispatcher)
        `when`(mockClient.send(any(TdApi.Function::class.java), any())).thenAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            handler?.onResult(TdApi.Ok())
            null
        }
        val c1 = ChatModel(301L, "A", "Hi", "10:00", 2, ChatType.DIRECT, "A", lastMessageId = 501L)
        val c2 = ChatModel(302L, "B", "Yo", "10:01", 0, ChatType.GROUP, "B", isMarkedUnread = true, lastMessageId = 502L)
        m.setChatsForTesting(listOf(c1, c2))

        val cleared = m.markChatsAsRead(listOf(301L, 302L, 301L))
        assertEquals(2, cleared)

        scheduler.advanceUntilIdle()
        m.flushChatListNowForTesting()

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

    @Test
    fun markChatsAsReadBoundsConcurrentRpcsToMaxFour(): Unit =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val chatMap =
                    (1L..20L).associateWith { id ->
                        ChatModel(
                            id = id,
                            title = "Chat $id",
                            lastMessage = "Msg $id",
                            time = "10:00",
                            unreadCount = 3,
                            chatType = ChatType.GROUP,
                            avatarLetters = "C",
                            isMarkedUnread = true,
                            lastMessageId = 1_000L + id,
                        )
                    }.toMutableMap()
                val inFlight = AtomicInteger(0)
                val peakInFlight = AtomicInteger(0)
                val completed = AtomicInteger(0)
                val expectedRpcs = 40
                val allDone = CountDownLatch(expectedRpcs)
                val flow =
                    ChatOpsFlow(
                        scope = scope,
                        tdClient = { null },
                        context = mockContext,
                        resultHandler = Client.ResultHandler { },
                        tag = "Test",
                        messages = MutableStateFlow(emptyMap()),
                        mutateChat = { _, _ -> false },
                        chatMap = chatMap,
                        mutateChats = { ids, transform ->
                            synchronized(chatMap) {
                                ids.forEach { id -> chatMap[id]?.let { chatMap[id] = transform(it) } }
                            }
                            true
                        },
                        sendQuery = {
                            val current = inFlight.incrementAndGet()
                            peakInFlight.accumulateAndGet(current, Math::max)
                            try {
                                delay(15L)
                                TdApi.Ok()
                            } finally {
                                inFlight.decrementAndGet()
                                completed.incrementAndGet()
                                allDone.countDown()
                            }
                        },
                    )

                val cleared = flow.markChatsAsRead((1L..20L).toList())
                assertEquals(20, cleared)
                assertTrue("Timed out waiting for bulk read RPCs", allDone.await(10, TimeUnit.SECONDS))
                assertEquals(expectedRpcs, completed.get())
                assertTrue(
                    "Peak concurrent RPCs ${peakInFlight.get()} exceeded ${ChatOpsFlow.MAX_CONCURRENT_BULK_READ_RPCS}",
                    peakInFlight.get() <= ChatOpsFlow.MAX_CONCURRENT_BULK_READ_RPCS,
                )
                assertEquals(ChatOpsFlow.MAX_CONCURRENT_BULK_READ_RPCS, peakInFlight.get())
            } finally {
                scope.cancel()
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun markChatsAsReadReleasesPermitWhenRpcFailsOrTimesOut() {
        val scheduler = TestCoroutineScheduler()
        val testDispatcher = StandardTestDispatcher(scheduler)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val chatMap =
                (1L..6L).associateWith { id ->
                    ChatModel(
                        id = id,
                        title = "Chat $id",
                        lastMessage = "Msg $id",
                        time = "10:00",
                        unreadCount = 2,
                        chatType = ChatType.GROUP,
                        avatarLetters = "C",
                        lastMessageId = 2_000L + id,
                    )
                }.toMutableMap()
            val succeededChats = mutableListOf<Long>()
            val flow =
                ChatOpsFlow(
                    scope = scope,
                    tdClient = { null },
                    context = mockContext,
                    resultHandler = Client.ResultHandler { },
                    tag = "Test",
                    messages = MutableStateFlow(emptyMap()),
                    mutateChat = { _, _ -> false },
                    chatMap = chatMap,
                    mutateChats = { ids, transform ->
                        ids.forEach { id -> chatMap[id]?.let { chatMap[id] = transform(it) } }
                        true
                    },
                    sendQuery = { query ->
                        val chatId = (query as TdApi.ViewMessages).chatId
                        when (chatId) {
                            1L -> throw IllegalStateException("TDLib error")
                            2L -> {
                                delay(ChatOpsFlow.BULK_READ_RPC_TIMEOUT_MS + 5_000L)
                                TdApi.Ok()
                            }
                            else -> {
                                synchronized(succeededChats) { succeededChats.add(chatId) }
                                TdApi.Ok()
                            }
                        }
                    },
                )
            flow.ioDispatcher = testDispatcher

            val cleared = flow.markChatsAsRead((1L..6L).toList())
            assertEquals(6, cleared)
            scheduler.advanceUntilIdle()

            assertEquals(listOf(3L, 4L, 5L, 6L), succeededChats.sorted())
        } finally {
            scope.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun markChatsAsReadDoesNotFlushSynchronouslyAndBatchesIntoOneMutateChats() {
        val scheduler = TestCoroutineScheduler()
        val testDispatcher = StandardTestDispatcher(scheduler)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val chatMap =
                (1L..5L).associateWith { id ->
                    ChatModel(
                        id = id,
                        title = "Chat $id",
                        lastMessage = "Msg $id",
                        time = "10:00",
                        unreadCount = 4,
                        chatType = ChatType.GROUP,
                        avatarLetters = "C",
                        isMarkedUnread = true,
                        lastMessageId = 3_000L + id,
                    )
                }.toMutableMap()
            val singleMutateCalls = AtomicInteger(0)
            val batchMutateCalls = AtomicInteger(0)
            val batchIds = mutableListOf<Long>()
            val flushNowCalls = AtomicInteger(0)
            val rpcCount = AtomicInteger(0)
            val flow =
                ChatOpsFlow(
                    scope = scope,
                    tdClient = { null },
                    context = mockContext,
                    resultHandler = Client.ResultHandler { },
                    tag = "Test",
                    messages = MutableStateFlow(emptyMap()),
                    mutateChat = { _, _ ->
                        singleMutateCalls.incrementAndGet()
                        false
                    },
                    chatMap = chatMap,
                    flushChatListNow = { flushNowCalls.incrementAndGet() },
                    mutateChats = { ids, transform ->
                        batchMutateCalls.incrementAndGet()
                        batchIds.addAll(ids)
                        ids.forEach { id -> chatMap[id]?.let { chatMap[id] = transform(it) } }
                        true
                    },
                    sendQuery = {
                        rpcCount.incrementAndGet()
                        TdApi.Ok()
                    },
                )
            flow.ioDispatcher = testDispatcher

            val cleared = flow.markChatsAsRead(listOf(1L, 2L, 3L, 2L, 4L, 5L))
            assertEquals(5, cleared)
            assertEquals("flushChatListNow must not be called synchronously", 0, flushNowCalls.get())
            assertEquals("mutateChat must not be called in bulk path", 0, singleMutateCalls.get())
            assertEquals("mutateChats must be called exactly once", 1, batchMutateCalls.get())
            assertEquals(listOf(1L, 2L, 3L, 4L, 5L), batchIds)
            assertEquals("RPCs must be dispatched off-thread via ioDispatcher", 0, rpcCount.get())
            assertTrue(chatMap.values.all { it.unreadCount == 0 && !it.isMarkedUnread })

            scheduler.advanceUntilIdle()
            assertEquals(10, rpcCount.get())
            assertEquals(0, flushNowCalls.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun markChatsAsReadBenchmark100UnreadOf500CachedChats(): Unit =
        runBlocking {
            val m = manager()
            val inFlight = AtomicInteger(0)
            val peakInFlight = AtomicInteger(0)
            val totalRpcs = AtomicInteger(0)
            val allDone = CountDownLatch(200)
            `when`(mockClient.send(any(TdApi.Function::class.java), any())).thenAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler?>(1)
                totalRpcs.incrementAndGet()
                val cur = inFlight.incrementAndGet()
                peakInFlight.accumulateAndGet(cur, Math::max)
                Thread {
                    Thread.sleep(2L)
                    inFlight.decrementAndGet()
                    handler?.onResult(TdApi.Ok())
                    allDone.countDown()
                }.start()
                null
            }
            val chats =
                (1..500).map { i ->
                    ChatModel(
                        id = i.toLong(),
                        title = "Chat $i",
                        lastMessage = "Msg $i",
                        time = "10:00",
                        unreadCount = if (i <= 100) 3 else 0,
                        chatType = ChatType.GROUP,
                        avatarLetters = "C",
                        isMarkedUnread = i <= 100,
                        lastMessageId = 10_000L + i,
                        lastMessageDate = 1_700_000_000L + i,
                    )
                }
            m.setChatsForTesting(chats)
            m.resetSortChatListInvocationCountForTesting()
            val unreadIds = (1L..100L).toList()

            val startNs = System.nanoTime()
            val cleared = m.markChatsAsRead(unreadIds)
            val elapsedNs = System.nanoTime() - startNs
            val sortCountBeforeFlush = m.sortChatListInvocationCountForTesting()

            assertTrue("Timed out waiting for 200 bulk RPCs", allDone.await(15, TimeUnit.SECONDS))
            m.flushChatListNowForTesting()
            val sortCountAfterFlush = m.sortChatListInvocationCountForTesting()

            println(
                "POSTFIX_METRICS: cleared=$cleared elapsedMs=${"%.3f".format(elapsedNs / 1_000_000.0)} " +
                    "totalRpcs=${totalRpcs.get()} peakConcurrentRpcs=${peakInFlight.get()} " +
                    "sortBeforeFlush=$sortCountBeforeFlush sortAfterFlush=$sortCountAfterFlush",
            )
            assertEquals(100, cleared)
            assertEquals(200, totalRpcs.get())
            assertTrue(
                "Peak concurrent RPCs ${peakInFlight.get()} exceeded ${ChatOpsFlow.MAX_CONCURRENT_BULK_READ_RPCS}",
                peakInFlight.get() <= ChatOpsFlow.MAX_CONCURRENT_BULK_READ_RPCS,
            )
            assertEquals(0, sortCountBeforeFlush)
            assertEquals(0, sortCountAfterFlush)
            assertTrue(m.chats.value.take(100).all { it.unreadCount == 0 && !it.isMarkedUnread })
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun mutateChatsUpdatesPendingAndChatMapWithoutSorting() {
        val scheduler = TestCoroutineScheduler()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
        try {
            val c1 = ChatModel(1L, "A", "Hi", "10:00", 3, ChatType.DIRECT, "A")
            val c2 = ChatModel(2L, "B", "Yo", "10:01", 2, ChatType.GROUP, "B", isMarkedUnread = true)
            val c3 = ChatModel(3L, "C", "Ok", "10:02", 5, ChatType.GROUP, "C")
            val chatMap = linkedMapOf(1L to c1, 3L to c3)
            val pendingChats = linkedMapOf(2L to c2)
            val chatsFlow = MutableStateFlow(listOf(c1, c3))
            val flushFlow = ChatListFlushFlow(scope, chatMap, pendingChats, chatsFlow)

            assertFalse(flushFlow.mutateChats(emptyList()) { it.copy(unreadCount = 0) })
            assertTrue(
                flushFlow.mutateChats(listOf(1L, 2L, 1L), needsSort = false) {
                    it.copy(unreadCount = 0, isMarkedUnread = false)
                },
            )
            assertEquals(0, chatMap[1L]?.unreadCount)
            assertEquals(5, chatMap[3L]?.unreadCount)
            assertEquals(0, pendingChats[2L]?.unreadCount)
            assertFalse(pendingChats[2L]?.isMarkedUnread == true)
            assertEquals(0, flushFlow.sortChatListInvocations.get())

            // Re-running same transform reports no change
            assertFalse(
                flushFlow.mutateChats(listOf(1L, 2L), needsSort = false) {
                    it.copy(unreadCount = 0, isMarkedUnread = false)
                },
            )
        } finally {
            scope.cancel()
        }
    }
}
