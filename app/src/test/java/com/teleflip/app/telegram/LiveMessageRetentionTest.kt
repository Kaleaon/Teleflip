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
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.`when`
import java.io.File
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
        extractMedia: (TdApi.MessageContent?) -> Pair<Int, String?> = { 0 to null },
        requestDownload: (Int, Int) -> Unit = { _, _ -> },
        isActiveChat: () -> Boolean = { true },
    ): HistoryFlow =
        HistoryFlow(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            context = mockContext,
            tdClient = { mockClient },
            messages = messagesFlow,
            chats = MutableStateFlow(emptyList()),
            chatMap = mutableMapOf(),
            pendingChats = mutableMapOf(),
            replacedMessageIds = replacedIds,
            downloadedFilePaths = BoundedCache(32),
            sendQuery = { TdApi.Ok() },
            toMessageModel = toModel,
            getSenderDisplayName = { "Alice" },
            extractMediaFileInfo = extractMedia,
            requestFileDownload = requestDownload,
            downloadFileSuspending = { null },
            activeChatCacheStore = { ChatCacheStore(cacheDir) },
            sortChatList = { it },
            reportOperationError = {},
            applyMessageRetention = { current, cid, updated ->
                val trimmed = LiveMessageRetentionPolicy.trimMessages(updated, isActiveChat = isActiveChat())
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
            val queuedDownloads = mutableListOf<Int>()
            val progressEvents = mutableListOf<Pair<Int, Int>>()

            val flow =
                buildHistoryFlow(
                    messagesFlow = messagesFlow,
                    replacedIds = replacedIds,
                    toModel = { msg ->
                        conversionCount++
                        modelMessage(msg.chatId, msg.id, (msg.content as? TdApi.MessageText)?.text?.text.orEmpty())
                    },
                    extractMedia = { content ->
                        val id = (content as? TdApi.MessageText)?.text?.text?.removePrefix("cloud-")?.toLongOrNull() ?: 0L
                        when {
                            id % 10L == 0L -> id.toInt() to null
                            id % 10L == 5L -> id.toInt() to "/already/downloaded/$id"
                            else -> 0 to null
                        }
                    },
                    requestDownload = { fileId, _ -> queuedDownloads.add(fileId) },
                )

            val result =
                flow.importChatHistoryFromCloud(chatId, autoDownloadMedia = true) { loaded, media ->
                    progressEvents.add(loaded to media)
                }

            assertEquals(600, result.first)
            assertEquals(60, result.second)
            assertEquals(60, queuedDownloads.size)
            assertEquals(6, progressEvents.size)
            assertEquals(600 to 60, progressEvents.last())
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, conversionCount)

            val retained = messagesFlow.value.getValue(chatId)
            assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, retained.size)
            assertEquals(350L, retained.first().id)
            assertEquals(600L, retained.last().id)
            assertFalse("Replaced message ID 500 must be excluded", retained.any { it.id == 500L })
            assertEquals("Existing message must win over cloud duplicate", "local-550", retained.first { it.id == 550L }.text)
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

        manager.chatDrafts[1L] = "unsent draft"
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

        assertEquals("unsent draft", manager.chatDrafts[1L])
        assertEquals(true, manager.subscriberCache[2L])
        assertEquals(2L, manager.chatIdToUserId[1L])
        assertEquals("+15550001", manager.userPhoneCache[2L])
    }

    private fun anyMessageSequence(): Sequence<CachedMessage> {
        any<Sequence<CachedMessage>>()
        return emptySequence()
    }

    private fun tdPoll(
        pollId: Long,
        questionText: String,
        totalVoterCount: Int = 1,
        isClosed: Boolean = false,
    ): TdApi.Poll =
        TdApi.Poll().apply {
            id = pollId
            question = TdApi.FormattedText(questionText, emptyArray())
            options =
                arrayOf(
                    TdApi.PollOption().apply {
                        text = TdApi.FormattedText("Yes", emptyArray())
                        voterCount = totalVoterCount
                        votePercentage = 100
                    },
                    TdApi.PollOption().apply {
                        text = TdApi.FormattedText("No", emptyArray())
                        voterCount = 0
                        votePercentage = 0
                    },
                )
            this.totalVoterCount = totalVoterCount
            this.isClosed = isClosed
            isAnonymous = true
            type = TdApi.PollTypeRegular()
        }

    private fun tdPollMessage(
        chatId: Long,
        messageId: Long,
        poll: TdApi.Poll,
    ): TdApi.Message =
        TdApi.Message().apply {
            id = messageId
            this.chatId = chatId
            date = (1_700_000_000L + messageId).toInt()
            isOutgoing = false
            content = TdApi.MessagePoll().apply { this.poll = poll }
        }

    @Test
    fun backgroundPinDeleteEditAndPollForClosedChatsDoNotInsertIntoMessagesOrWipeDiskCache() {
        val store = ChatCacheStore(cacheDir)
        val manager = newManager()

        val closedDiskByChat =
            (201L..204L).associateWith { chatId ->
                (1L..3L).map { id -> modelMessage(chatId, id, "cached-$chatId-$id") }
            }
        closedDiskByChat.forEach { (chatId, msgs) ->
            store.saveMessages(chatId, msgs.map { CachedMessage.fromModel(it) })
        }

        val closedPinChat = ChatModel(201L, "Closed Pin Chat", "cached-201-3", "10:00", 0, ChatType.GROUP, "CP")
        manager.setChatsForTesting(listOf(closedPinChat))
        manager.setMessagesForTesting(mapOf(1L to listOf(modelMessage(1L, 10L, "resident"))))
        manager.snapshotMessagesForTesting()

        val beforeMap = manager.messages.value

        manager.onResult(
            TdApi.UpdateMessageIsPinned().apply {
                chatId = 201L
                messageId = 2L
                isPinned = true
            },
        )
        manager.onResult(
            TdApi.UpdateDeleteMessages().apply {
                chatId = 202L
                messageIds = longArrayOf(1L, 2L)
                isPermanent = true
                fromCache = false
            },
        )
        manager.onResult(
            TdApi.UpdateMessageEdited().apply {
                chatId = 203L
                messageId = 1L
                editDate = 1_700_000_200
                replyMarkup = TdApi.ReplyMarkupInlineKeyboard()
            },
        )
        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = 9001L, questionText = "Closed chat poll")))

        assertSame("Non-resident updates must preserve _messages map identity", beforeMap, manager.messages.value)
        assertEquals(setOf(1L), manager.messages.value.keys)
        assertEquals(
            "UpdateMessageIsPinned must still mirror pinned IDs into chatMap for closed chats",
            listOf(2L),
            manager.chatMap[201L]?.getEffectivePinnedMessageIds(),
        )

        manager.snapshotMessagesForTesting()
        closedDiskByChat.forEach { (chatId, expected) ->
            assertEquals(
                "Disk cache for closed chat $chatId must stay intact",
                expected,
                store.loadMessages(chatId).map { it.toModel() },
            )
        }
    }

    @Test
    fun nonMatchingUpdatePollPreservesMapIdentityAndMatchingUpdatePollCopiesOnlyMatchingChats() {
        val saveCalls = AtomicInteger(0)
        val storeSpy = spy(ChatCacheStore(cacheDir))
        doAnswer { invocation ->
            saveCalls.incrementAndGet()
            invocation.callRealMethod()
        }.`when`(storeSpy).saveMessages(anyLong(), anyMessageSequence())

        val manager =
            TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> storeSpy }).apply {
                setTdClientForTesting(mockClient)
            }

        val initialPoll = tdPoll(pollId = 500L, questionText = "Initial question", totalVoterCount = 1)
        manager.handleIncomingMessageForTesting(tdPollMessage(chatId = 1L, messageId = 11L, poll = initialPoll))
        manager.handleIncomingMessageForTesting(tdPollMessage(chatId = 2L, messageId = 22L, poll = initialPoll))
        manager.handleIncomingMessageForTesting(tdMessage(chatId = 3L, id = 33L, text = "plain-chat"))
        manager.snapshotMessagesForTesting()
        saveCalls.set(0)

        val beforeMap = manager.messages.value
        val chat1Before = beforeMap.getValue(1L)
        val chat2Before = beforeMap.getValue(2L)
        val chat3Before = beforeMap.getValue(3L)

        // Non-matching poll update must preserve map identity, copy zero lists, and trigger zero disk writes
        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = 999L, questionText = "Unrelated poll", totalVoterCount = 9)))
        assertSame(beforeMap, manager.messages.value)
        assertSame(chat1Before, manager.messages.value.getValue(1L))
        assertSame(chat2Before, manager.messages.value.getValue(2L))
        assertSame(chat3Before, manager.messages.value.getValue(3L))
        manager.snapshotMessagesForTesting()
        assertEquals(0, saveCalls.get())

        // Matching poll update updates every matching resident chat while keeping unrelated chat list reference
        manager.onResult(
            TdApi.UpdatePoll(
                tdPoll(pollId = 500L, questionText = "Updated question", totalVoterCount = 42, isClosed = true),
            ),
        )
        assertEquals("Updated question", manager.messages.value.getValue(1L).single().pollQuestion)
        assertEquals(42, manager.messages.value.getValue(1L).single().pollTotalVoters)
        assertTrue(manager.messages.value.getValue(1L).single().pollIsClosed)
        assertEquals("Updated question", manager.messages.value.getValue(2L).single().pollQuestion)
        assertEquals(42, manager.messages.value.getValue(2L).single().pollTotalVoters)
        assertTrue(manager.messages.value.getValue(2L).single().pollIsClosed)
        assertSame(
            "Unrelated resident chat list must not be copied",
            chat3Before,
            manager.messages.value.getValue(3L),
        )
    }

    @Test
    fun snapshotMessagesSkipsUninitializedEmptyListButPersistsResidentPermanentDeletion() {
        val store = ChatCacheStore(cacheDir)
        val manager = newManager()

        // Uninitialized empty list in _messages must NOT overwrite an existing disk cache
        val uninitializedDisk = (1L..5L).map { id -> modelMessage(301L, id, "keep-$id") }
        store.saveMessages(301L, uninitializedDisk.map { CachedMessage.fromModel(it) })
        manager.setMessagesForTesting(mapOf(301L to emptyList()))
        manager.snapshotMessagesForTesting()
        assertEquals(uninitializedDisk, store.loadMessages(301L).map { it.toModel() })

        // Resident chat with prior saved fingerprint MUST persist empty list when all messages are deleted
        val residentMsgs = listOf(modelMessage(302L, 1L, "first"), modelMessage(302L, 2L, "second"))
        manager.setMessagesForTesting(mapOf(302L to residentMsgs))
        manager.snapshotMessagesForTesting()
        assertEquals(residentMsgs, store.loadMessages(302L).map { it.toModel() })

        manager.onResult(
            TdApi.UpdateDeleteMessages().apply {
                chatId = 302L
                messageIds = longArrayOf(1L, 2L)
                isPermanent = true
                fromCache = false
            },
        )
        assertEquals(emptyList<MessageModel>(), manager.messages.value[302L])

        manager.snapshotMessagesForTesting()
        assertEquals(emptyList<MessageModel>(), store.loadMessages(302L).map { it.toModel() })
    }

    @Test
    fun burstOf50ClosedChatUpdatesPreservesSizeMapIdentityAndZeroSaveWrites() {
        val saveCalls = AtomicInteger(0)
        val storeSpy = spy(ChatCacheStore(cacheDir))
        doAnswer { invocation ->
            saveCalls.incrementAndGet()
            invocation.callRealMethod()
        }.`when`(storeSpy).saveMessages(anyLong(), anyMessageSequence())

        val manager =
            TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> storeSpy }).apply {
                setTdClientForTesting(mockClient)
            }

        // Seed 50 closed chats on disk and 2 resident chats in memory
        for (chatId in 1001L..1050L) {
            storeSpy.saveMessages(
                chatId,
                listOf(CachedMessage.fromModel(modelMessage(chatId, 1L, "disk-$chatId"))),
            )
        }
        manager.setMessagesForTesting(
            mapOf(
                1L to listOf(modelMessage(1L, 10L, "resident-1")),
                2L to listOf(modelMessage(2L, 20L, "resident-2")),
            ),
        )
        manager.snapshotMessagesForTesting()
        saveCalls.set(0)

        val beforeSize = manager.messages.value.size
        val beforeMap = manager.messages.value

        for (i in 0 until 50) {
            val closedChatId = 1001L + i
            when (i % 4) {
                0 -> {
                    manager.onResult(
                        TdApi.UpdateMessageIsPinned().apply {
                            chatId = closedChatId
                            messageId = 1L
                            isPinned = true
                        },
                    )
                }
                1 -> {
                    manager.onResult(
                        TdApi.UpdateDeleteMessages().apply {
                            chatId = closedChatId
                            messageIds = longArrayOf(1L)
                            isPermanent = true
                            fromCache = false
                        },
                    )
                }
                2 -> {
                    manager.onResult(
                        TdApi.UpdateMessageEdited().apply {
                            chatId = closedChatId
                            messageId = 1L
                            editDate = 1_700_000_500 + i
                            replyMarkup = TdApi.ReplyMarkupInlineKeyboard()
                        },
                    )
                }
                else -> {
                    manager.onResult(
                        TdApi.UpdatePoll(tdPoll(pollId = 50_000L + i, questionText = "Closed poll $i")),
                    )
                }
            }
        }

        manager.snapshotMessagesForTesting()

        assertEquals(beforeSize, manager.messages.value.size)
        assertSame(beforeMap, manager.messages.value)
        assertEquals(0, saveCalls.get())
        assertEquals(1, storeSpy.loadMessages(1001L).size)
        assertEquals(1, storeSpy.loadMessages(1050L).size)
    }
}
