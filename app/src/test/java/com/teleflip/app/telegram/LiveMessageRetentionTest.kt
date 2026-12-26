package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.StickerItem
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@Suppress("LargeClass")
class LiveMessageRetentionTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)
        mockClient = mock(Client::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)

        cacheDir =
            File.createTempFile("live-retention-test", "").apply {
                delete()
                mkdirs()
            }
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
        cacheDir.deleteRecursively()
    }

    private fun newManager(): TelegramManager =
        TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> ChatCacheStore(cacheDir) }).apply {
            setTdClientForTesting(mockClient)
        }

    private fun tdMessage(
        chatId: Long,
        id: Long,
        text: String = "msg-$id",
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            date = (1_700_000_000L + id).toInt()
            isOutgoing = false
            content =
                TdApi.MessageText().apply {
                    this.text = TdApi.FormattedText(text, emptyArray())
                }
        }

    private fun modelMessage(
        chatId: Long,
        id: Long,
        text: String = "msg-$id",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = text,
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.NONE,
        )

    @Test
    fun openingAndClosing30ChatsWith200MessagesBoundsResidentChatsAndTail() {
        val manager = newManager()

        for (chatNum in 1..30) {
            val chatId = chatNum.toLong()
            manager.openChat(chatId)
            val batch = (200L downTo 1L).map { id -> tdMessage(chatId, id) }.toTypedArray()
            manager.handleMessagesListForTesting(batch)
            assertEquals(200, manager.messages.value.getValue(chatId).size)
            manager.closeChat(chatId)
        }

        val resident = manager.messages.value
        assertEquals(LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS, resident.size)
        // Only the 15 most recently visited chats (16..30) remain resident
        for (chatId in 16L..30L) {
            val msgs = resident[chatId]
            assertNotNull("Chat $chatId should remain resident", msgs)
            assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, msgs!!.size)
            assertEquals(151L, msgs.first().id)
            assertEquals(200L, msgs.last().id)
        }
        for (chatId in 1L..15L) {
            assertFalse("Evicted chat $chatId should not be resident", resident.containsKey(chatId))
        }
    }

    @Test
    fun appendMessageForClosedChatsEnforcesCapsWhileUpdatingChatMapPreviews() {
        val manager = newManager()
        val chats =
            (1L..25L).map { id ->
                ChatModel(id, "Chat $id", "old", "09:00", 0, ChatType.DIRECT, "C")
            }
        manager.setChatsForTesting(chats)

        // Pin chat 1 as open so LRU eviction must never drop it
        manager.openChat(1L)
        manager.appendMessageForTesting(1L, modelMessage(1L, 1L, "open-msg"))

        // Append 70 messages to closed chat 2 -> capped at 50 newest
        for (msgId in 1L..70L) {
            manager.appendMessageForTesting(2L, modelMessage(2L, msgId, "latest-$msgId"))
        }
        val chat2Msgs = manager.messages.value.getValue(2L)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, chat2Msgs.size)
        assertEquals(21L, chat2Msgs.first().id)
        assertEquals(70L, chat2Msgs.last().id)
        assertEquals("latest-70", manager.chatMap[2L]?.lastMessage)

        // Append messages across closed chats 3..25 -> resident chat count stays <= 15 and chat 1 stays pinned
        for (chatId in 3L..25L) {
            manager.appendMessageForTesting(chatId, modelMessage(chatId, 100L, "preview-$chatId"))
            assertTrue(
                "Resident chats must stay within cap",
                manager.messages.value.size <= LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS,
            )
            assertTrue("Open chat 1 must stay pinned", manager.messages.value.containsKey(1L))
            assertEquals("preview-$chatId", manager.chatMap[chatId]?.lastMessage)
        }
        // Even evicted chat 2 still kept its chatMap preview
        assertEquals("latest-70", manager.chatMap[2L]?.lastMessage)
    }

    @Test
    fun upwardPaginationInOpenChatPreservesOlderHeadAndTrimsNewestEnd() {
        val manager = newManager()
        val chatId = 42L
        manager.openChat(chatId)

        // Load newest 250 messages (IDs 101..350)
        val initial = (350L downTo 101L).map { id -> tdMessage(chatId, id) }.toTypedArray()
        manager.handleMessagesListForTesting(initial)
        assertEquals(250, manager.messages.value.getValue(chatId).size)
        assertEquals(101L, manager.messages.value.getValue(chatId).first().id)

        // Scroll up: load older page (IDs 51..100)
        val olderPage = (100L downTo 51L).map { id -> tdMessage(chatId, id) }.toTypedArray()
        manager.handleMessagesListForTesting(olderPage)

        val afterScrollUp = manager.messages.value.getValue(chatId)
        assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, afterScrollUp.size)
        assertEquals("Oldest fetched message must stay at head", 51L, afterScrollUp.first().id)
        assertEquals(300L, afterScrollUp.last().id)

        // Closing the chat trims back to newest tail of the window
        manager.closeChat(chatId)
        val afterClose = manager.messages.value.getValue(chatId)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, afterClose.size)
        assertEquals(251L, afterClose.first().id)
        assertEquals(300L, afterClose.last().id)
    }

    @Test
    fun importChatHistoryFromCloudBoundsRetainedMessagesWhilePreservingReturnCount() =
        runBlocking {
            val manager = newManager()
            val chatId = 777L
            val allCloud = (400L downTo 1L).map { id -> tdMessage(chatId, id) }

            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                if (query is TdApi.GetChatHistory) {
                    val page =
                        if (query.fromMessageId == 0L) {
                            allCloud.take(100)
                        } else {
                            allCloud.filter { it.id < query.fromMessageId }.take(100)
                        }
                    handler.onResult(TdApi.Messages(page.size, page.toTypedArray()))
                }
                null
            }.`when`(mockClient).send(any(), any())

            // Closed chat import -> retains 50 newest, reports full 400 imported
            val closedResult = manager.importChatHistoryFromCloud(chatId, autoDownloadMedia = false)
            assertEquals(400, closedResult.first)
            assertEquals(0, closedResult.second)
            val closedMsgs = manager.messages.value.getValue(chatId)
            assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, closedMsgs.size)
            assertEquals(351L, closedMsgs.first().id)
            assertEquals(400L, closedMsgs.last().id)

            // Open chat import -> retains 250 newest, reports full 400 imported
            manager.openChat(chatId)
            val openResult = manager.importChatHistoryFromCloud(chatId, autoDownloadMedia = false)
            assertEquals(400, openResult.first)
            val openMsgs = manager.messages.value.getValue(chatId)
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, openMsgs.size)
            assertEquals(151L, openMsgs.first().id)
            assertEquals(400L, openMsgs.last().id)
        }

    private fun buildHistoryFlow(
        messagesFlow: MutableStateFlow<Map<Long, List<MessageModel>>>,
        replacedIds: BoundedCache<Pair<Long, Long>, Long> = BoundedCache(32),
        toModel: (TdApi.Message) -> MessageModel = { msg ->
            modelMessage(msg.chatId, msg.id, (msg.content as? TdApi.MessageText)?.text?.text.orEmpty())
        },
        inspectMedia: (TdApi.MessageContent?) -> MediaFileInfoFlow.InspectedMediaFile? = { null },
        requestEphemeral: (Int, Int) -> Boolean = { _, _ -> false },
        cancelEphemeral: (Int) -> Boolean = { false },
        awaitEphemeral: suspend (Int, () -> Boolean) -> Boolean = { _, startDownload -> startDownload() },
    ): HistoryFlow =
        HistoryFlow(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            context = mockContext,
            tdClient = { mockClient },
            messages = messagesFlow,
            chatMap = mutableMapOf(),
            pendingChats = mutableMapOf(),
            replacedMessageIds = replacedIds,
            downloadedFilePaths = BoundedCache(32),
            sendQuery = { TdApi.Ok() },
            toMessageModel = toModel,
            getSenderDisplayName = { "Alice" },
            inspectMediaFile = inspectMedia,
            requestEphemeralDownload = requestEphemeral,
            cancelEphemeralDownload = cancelEphemeral,
            awaitEphemeralDownload = awaitEphemeral,
            downloadFileSuspending = { null },
            activeChatCacheStore = { ChatCacheStore(cacheDir) },
            scheduleChatListFlush = {},
            reportOperationError = {},
            applyMessageRetention = { current, cid, updated ->
                val trimmed = LiveMessageRetentionPolicy.trimMessages(updated, isActiveChat = true)
                current + (cid to trimmed)
            },
        )

    @Test
    fun importChatHistoryFromCloudStreamsBoundedConversionsPreservesExistingAndMediaCounts(): Unit =
        runBlocking {
            val chatId = 778L
            val allCloud = (600L downTo 1L).map { id -> tdMessage(chatId, id, "cloud-$id") }
            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                if (query is TdApi.GetChatHistory) {
                    val page =
                        if (query.fromMessageId == 0L) {
                            allCloud.take(100)
                        } else {
                            allCloud.filter { it.id < query.fromMessageId }.take(100)
                        }
                    handler.onResult(TdApi.Messages(page.size, page.toTypedArray()))
                }
                null
            }.`when`(mockClient).send(any(), any())

            val existing = listOf(modelMessage(chatId, 10L, "local-10"), modelMessage(chatId, 550L, "local-550"))
            val messagesFlow = MutableStateFlow(mapOf(chatId to existing))
            val replacedIds = BoundedCache<Pair<Long, Long>, Long>(16).apply { this[chatId to 500L] = 999L }
            var conversionCount = 0
            val inspectedIds = CopyOnWriteArrayList<Long>()
            val queuedDownloads = CopyOnWriteArrayList<Int>()
            val progressEvents = CopyOnWriteArrayList<Pair<Int, Int>>()

            val flow =
                buildHistoryFlow(
                    messagesFlow = messagesFlow,
                    replacedIds = replacedIds,
                    toModel = { msg ->
                        conversionCount++
                        modelMessage(msg.chatId, msg.id, (msg.content as? TdApi.MessageText)?.text?.text.orEmpty())
                    },
                    inspectMedia = { content ->
                        val id = (content as? TdApi.MessageText)?.text?.text?.removePrefix("cloud-")?.toLongOrNull() ?: 0L
                        inspectedIds.add(id)
                        when {
                            id % 10L == 0L ->
                                MediaFileInfoFlow.InspectedMediaFile(
                                    fileId = id.toInt(),
                                    localPath = null,
                                    mediaType = AutoDownloadMediaType.PHOTOS,
                                    fileBytes = 100_000L,
                                    canAutoDownload = true,
                                )
                            id % 10L == 5L ->
                                MediaFileInfoFlow.InspectedMediaFile(
                                    fileId = id.toInt(),
                                    localPath = "/already/downloaded/$id",
                                    mediaType = AutoDownloadMediaType.PHOTOS,
                                    fileBytes = 100_000L,
                                    canAutoDownload = false,
                                )
                            else -> null
                        }
                    },
                    requestEphemeral = { fileId, _ ->
                        queuedDownloads.add(fileId)
                        true
                    },
                )

            val result =
                flow.importChatHistoryFromCloud(chatId, autoDownloadMedia = true) { loaded, media ->
                    progressEvents.add(loaded to media)
                }

            assertEquals(600, result.first)
            assertEquals(25, result.second)
            assertEquals(25, queuedDownloads.size)
            assertTrue("Only retained message media should be queued", queuedDownloads.all { it in 350..600 && it != 500 })
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, inspectedIds.size)
            assertTrue("Only retained messages should be inspected", inspectedIds.all { it in 350L..600L && it != 500L })
            assertEquals(600 to 25, progressEvents.last())
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, conversionCount)

            val retained = messagesFlow.value.getValue(chatId)
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, retained.size)
            assertEquals(350L, retained.first().id)
            assertEquals(600L, retained.last().id)
            assertFalse("Replaced message ID 500 must be excluded", retained.any { it.id == 500L })
            assertEquals("Existing message must win over cloud duplicate", "local-550", retained.first { it.id == 550L }.text)
        }

    @Test
    fun importChatHistoryFromCloudBoundsConcurrencyAndCancelsActiveEphemeralDownloads(): Unit =
        runBlocking {
            val chatId = 780L
            val allCloud = (10L downTo 1L).map { id -> tdMessage(chatId, id, "cloud-$id") }
            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                if (query is TdApi.GetChatHistory) {
                    val page = if (query.fromMessageId == 0L) allCloud else emptyList()
                    handler.onResult(TdApi.Messages(page.size, page.toTypedArray()))
                }
                null
            }.`when`(mockClient).send(any(), any())

            val activeNow = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val startedIds = CopyOnWriteArrayList<Int>()
            val cancelledIds = CopyOnWriteArrayList<Int>()
            val twoActive = CompletableDeferred<Unit>()
            val releaseGate = CompletableDeferred<Unit>()

            val flow =
                buildHistoryFlow(
                    messagesFlow = MutableStateFlow(emptyMap()),
                    inspectMedia = { content ->
                        val id = (content as? TdApi.MessageText)?.text?.text?.removePrefix("cloud-")?.toIntOrNull() ?: 0
                        MediaFileInfoFlow.InspectedMediaFile(
                            fileId = id,
                            localPath = null,
                            mediaType = AutoDownloadMediaType.PHOTOS,
                            fileBytes = 100_000L,
                            canAutoDownload = id > 0,
                        )
                    },
                    requestEphemeral = { fileId, _ ->
                        startedIds.add(fileId)
                        true
                    },
                    cancelEphemeral = { fileId ->
                        cancelledIds.add(fileId)
                        true
                    },
                    awaitEphemeral = { _, startDownload ->
                        if (!startDownload()) {
                            false
                        } else {
                            val current = activeNow.incrementAndGet()
                            maxActive.accumulateAndGet(current, Math::max)
                            if (current == HistoryFlow.MAX_CONCURRENT_IMPORT_DOWNLOADS) {
                                twoActive.complete(Unit)
                            }
                            try {
                                releaseGate.await()
                                true
                            } finally {
                                activeNow.decrementAndGet()
                            }
                        }
                    },
                )

            var caughtCancellation = false
            val importJob =
                launch {
                    try {
                        flow.importChatHistoryFromCloud(chatId, autoDownloadMedia = true)
                    } catch (_: CancellationException) {
                        caughtCancellation = true
                    }
                }

            withTimeout(5_000L) { twoActive.await() }
            assertEquals(HistoryFlow.MAX_CONCURRENT_IMPORT_DOWNLOADS, maxActive.get())
            assertEquals(HistoryFlow.MAX_CONCURRENT_IMPORT_DOWNLOADS, startedIds.size)

            importJob.cancel()
            importJob.join()

            assertTrue("Cancelled import must throw CancellationException", caughtCancellation)
            assertEquals(startedIds.toSet(), cancelledIds.toSet())
            assertEquals(0, activeNow.get())
        }

    @Test
    @Suppress("DEPRECATION")
    fun fetchAllCloudMessagesRespectsMaxBoundAndCancellation(): Unit =
        runBlocking {
            val chatId = 781L
            val allCloud = (400L downTo 1L).map { id -> tdMessage(chatId, id) }
            var getHistoryCalls = 0
            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                if (query is TdApi.GetChatHistory) {
                    getHistoryCalls++
                    val page =
                        if (query.fromMessageId == 0L) {
                            allCloud.take(query.limit)
                        } else {
                            allCloud.filter { it.id < query.fromMessageId }.take(query.limit)
                        }
                    handler.onResult(TdApi.Messages(page.size, page.toTypedArray()))
                }
                null
            }.`when`(mockClient).send(any(), any())

            val flow = buildHistoryFlow(messagesFlow = MutableStateFlow(emptyMap()))
            val bounded = flow.fetchAllCloudMessages(chatId)
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, bounded.size)
            assertEquals(3, getHistoryCalls)

            getHistoryCalls = 0
            var caughtCancellation = false
            val job =
                launch {
                    try {
                        flow.fetchAllCloudMessages(chatId) {
                            cancel("stop paging")
                        }
                    } catch (_: CancellationException) {
                        caughtCancellation = true
                    }
                }
            job.join()

            assertTrue("Cancelled fetchAllCloudMessages must throw CancellationException", caughtCancellation)
            assertEquals("Cancellation after first page must stop GetChatHistory calls", 1, getHistoryCalls)
        }

    @Test
    fun importChatHistoryFromCloudHandlesOutOfOrderBatchesAndCancellationSafely(): Unit =
        runBlocking {
            val chatId = 779L
            val outOfOrderBatches =
                listOf(
                    (100L downTo 1L).map { tdMessage(chatId, it) },
                    (200L downTo 101L).map { tdMessage(chatId, it) },
                    (300L downTo 201L).map { tdMessage(chatId, it) },
                    (400L downTo 301L).map { tdMessage(chatId, it) },
                )
            var batchIndex = 0
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                val page = outOfOrderBatches.getOrElse(batchIndex++) { emptyList() }
                handler.onResult(TdApi.Messages(page.size, page.toTypedArray()))
                null
            }.`when`(mockClient).send(any(), any())

            val outOfOrderFlow = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
            val result = buildHistoryFlow(messagesFlow = outOfOrderFlow).importChatHistoryFromCloud(chatId, autoDownloadMedia = false)
            assertEquals(400, result.first)
            val retained = outOfOrderFlow.value.getValue(chatId)
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, retained.size)
            assertEquals(151L, retained.first().id)
            assertEquals(400L, retained.last().id)

            // Cancellation mid-stream must throw CancellationException and leave existing state intact
            batchIndex = 0
            val initial = listOf(modelMessage(chatId, 42L, "keep-me"))
            val cancelFlow = MutableStateFlow(mapOf(chatId to initial))
            val cancelHistoryFlow = buildHistoryFlow(messagesFlow = cancelFlow)
            var caughtCancellation = false
            val job =
                launch {
                    try {
                        cancelHistoryFlow.importChatHistoryFromCloud(chatId, autoDownloadMedia = false) { _, _ ->
                            cancel("user cancelled")
                        }
                    } catch (_: CancellationException) {
                        caughtCancellation = true
                    }
                }
            job.join()

            assertTrue("Cancelled import must throw CancellationException", caughtCancellation)
            assertEquals("Cancelled import must not overwrite live messages", initial, cancelFlow.value[chatId])
        }

    @Test
    fun jumpToOlderMessageTargetRemainsInWindowUntilChatCloses() {
        val manager = newManager()
        val chatId = 88L
        manager.openChat(chatId)

        // Load 250 recent messages (IDs 1001..1250)
        val recent = (1250L downTo 1001L).map { id -> tdMessage(chatId, id) }.toTypedArray()
        manager.handleMessagesListForTesting(recent)
        assertEquals(250, manager.messages.value.getValue(chatId).size)

        // Simulate jumpToDate / jumpToMessage landing on message ID 50 followed by surrounding 30-message window
        manager.handleMessagesListForTesting(arrayOf(tdMessage(chatId, 50L, "target-50")))
        val surrounding = (65L downTo 35L).map { id -> tdMessage(chatId, id) }.toTypedArray()
        manager.handleMessagesListForTesting(surrounding)

        val openWindow = manager.messages.value.getValue(chatId)
        assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, openWindow.size)
        assertTrue("Jumped target message 50 must remain resident while open", openWindow.any { it.id == 50L })
        assertEquals(35L, openWindow.first().id)

        // Closing the chat trims back to the newest tail
        manager.closeChat(chatId)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, manager.messages.value.getValue(chatId).size)
    }

    @Test
    @Suppress("DEPRECATION")
    fun onTrimMemoryEvictsInactiveChatsPreservesOpenChatAndLeavesDiskCacheIntact() {
        val store = ChatCacheStore(cacheDir)
        val manager = newManager()

        // Seed disk cache for chats 1 and 2
        val chat1Disk = (1L..10L).map { id -> modelMessage(1L, id) }
        val chat2Disk = (1L..10L).map { id -> modelMessage(2L, id) }
        store.saveMessages(1L, chat1Disk.map { CachedMessage.fromModel(it) })
        store.saveMessages(2L, chat2Disk.map { CachedMessage.fromModel(it) })

        manager.openChat(1L)
        manager.handleMessagesListForTesting((120L downTo 1L).map { id -> tdMessage(1L, id) }.toTypedArray())
        manager.handleMessagesListForTesting((40L downTo 1L).map { id -> tdMessage(2L, id) }.toTypedArray())
        manager.handleMessagesListForTesting((40L downTo 1L).map { id -> tdMessage(3L, id) }.toTypedArray())

        // RUNNING_LOW drops chats 2 and 3, preserves open chat 1's 120 messages
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(setOf(1L), manager.messages.value.keys)
        assertEquals(120, manager.messages.value.getValue(1L).size)

        // Running snapshotMessages after trim must NOT wipe evicted chat 2's disk file
        manager.snapshotMessagesForTesting()
        assertEquals(chat2Disk, store.loadMessages(2L).map { it.toModel() })

        // RUNNING_CRITICAL / UI_HIDDEN trims open chat 1 to inactive tail limit (50)
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(setOf(1L), manager.messages.value.keys)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, manager.messages.value.getValue(1L).size)
        assertEquals(120L, manager.messages.value.getValue(1L).last().id)
    }

    @Test
    fun getInstanceOrNullDoesNotConstructNewManager() {
        TelegramManager.resetInstanceForTesting()
        assertNull(TelegramManager.getInstanceOrNull())
    }

    @Test
    fun snapshotMessagesTracksLightweightFingerprintsAndDoesNotPinEvictedLists() {
        val manager = newManager()
        val store = ChatCacheStore(cacheDir)

        val evictedList = (1L..20L).map { id -> modelMessage(100L, id, "evict-me-$id") }
        manager.setMessagesForTesting(mapOf(100L to evictedList))
        manager.snapshotMessagesForTesting()
        assertEquals(evictedList, store.loadMessages(100L).map { it.toModel() })

        // Evict chat 100 from _messages and snapshot again
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        manager.snapshotMessagesForTesting()

        // Evicted chat is gone from RAM while its disk cache file stays intact
        assertFalse(manager.messages.value.containsKey(100L))
        assertEquals(evictedList, store.loadMessages(100L).map { it.toModel() })

        // Verify TelegramManager holds no Map<Long, List<MessageModel>> field for lastSavedMessages
        val messageListFields =
            TelegramManager::class.java.declaredFields.filter { field ->
                field.name == "lastSavedMessages"
            }
        assertTrue("Legacy lastSavedMessages full-map field must be removed", messageListFields.isEmpty())
    }

    @Test
    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    fun runningLowTrimClearsTier1HeavyCachesAndInlineBotsWhileKeepingDraftsAndLookupCaches() {
        val manager = newManager()
        manager.forumTopicsCache[1L] = listOf(ForumTopicModel(topicId = 10L, name = "General"))
        manager.groupMembersCache[1L] = listOf(GroupMember(userId = 2L, name = "Bob"))
        manager.userCache[2L] = TdApi.User().apply { id = 2L }
        manager.chatNotificationSettingsCache[1L] = TdApi.ChatNotificationSettings()
        TelegramManager.registerCustomEmojiSticker("custom_emoji_trim_test", StickerItem(501))

        val botByUsernameField = InlineBotEngine::class.java.getDeclaredField("botByUsername").apply { isAccessible = true }
        val botByUsername = botByUsernameField.get(manager.inlineBots) as BoundedCache<String, Any>
        val cachedBotClass = InlineBotEngine::class.java.declaredClasses.first { it.simpleName == "CachedInlineBot" }
        val cachedBotCtor = cachedBotClass.getDeclaredConstructor(Long::class.java, Boolean::class.java).apply { isAccessible = true }
        botByUsername["gif"] = cachedBotCtor.newInstance(99L, true)

        manager.chatDrafts[1L] = com.teleflip.app.model.ChatDraft(text = "unsent draft")
        manager.subscriberCache[2L] = true
        manager.chatIdToUserId[1L] = 2L
        manager.userPhoneCache[2L] = "+15550001"

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)

        assertEquals(0, manager.forumTopicsCache.size())
        assertEquals(0, manager.groupMembersCache.size())
        assertEquals(0, manager.userCache.size())
        assertEquals(0, manager.chatNotificationSettingsCache.size())
        assertNull(TelegramManager.getCustomEmojiSticker("custom_emoji_trim_test"))
        assertEquals(0, botByUsername.size())

        assertEquals("unsent draft", manager.chatDrafts[1L]?.text)
        assertEquals(true, manager.subscriberCache[2L])
        assertEquals(2L, manager.chatIdToUserId[1L])
        assertEquals("+15550001", manager.userPhoneCache[2L])
    }
}
