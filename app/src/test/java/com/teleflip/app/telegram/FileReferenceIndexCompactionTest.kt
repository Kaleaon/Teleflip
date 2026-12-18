package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PaidMediaItem
import com.teleflip.app.storage.ChatCacheStore
import com.teleflip.app.storage.FallbackMediaResolver
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File

class FileReferenceIndexCompactionTest {
    @Rule
    @JvmField
    val folder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client
    private lateinit var cacheDir: File
    private lateinit var manager: TelegramManager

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
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)
        `when`(mockEditor.putBoolean(anyString(), anyBoolean())).thenReturn(mockEditor)
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)

        CustomEmojiRegistry.clear()
        FallbackMediaResolver.clearResolvedPathCache()
        FallbackMediaResolver.applicationContext = null
        FallbackMediaResolver.timeProvider = System::currentTimeMillis

        cacheDir = folder.newFolder("cache")
        manager =
            TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> ChatCacheStore(cacheDir) }).apply {
                setTdClientForTesting(mockClient)
            }
    }

    @After
    fun tearDown() {
        CustomEmojiRegistry.clear()
        FallbackMediaResolver.clearResolvedPathCache()
        FallbackMediaResolver.applicationContext = null
        FallbackMediaResolver.timeProvider = System::currentTimeMillis
        TelegramManager.resetInstanceForTesting()
    }

    private fun sampleChat(
        id: Long,
        avatarFileId: Int = 0,
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "Hello",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "C",
            avatarFileId = avatarFileId,
        )

    private fun sampleMessage(
        id: Long,
        chatId: Long,
        mediaFileId: Int = 0,
        linkPreviewPhotoFileId: Int = 0,
        paidMediaFileIds: List<Int> = emptyList(),
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = "Msg $id",
            time = "10:05",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = if (mediaFileId > 0) MediaType.PHOTO else MediaType.NONE,
            mediaFileId = mediaFileId,
            linkPreview =
                if (linkPreviewPhotoFileId > 0) {
                    LinkPreviewSummary(
                        url = "https://example.com/$id",
                        title = "Link $id",
                        photoFileId = linkPreviewPhotoFileId,
                        photoFilePath = null,
                    )
                } else {
                    null
                },
            paidMediaItems =
                paidMediaFileIds.map { fileId ->
                    PaidMediaItem(
                        fileId = fileId,
                        filePath = null,
                    )
                },
        )

    private fun tdPhotoMessage(
        chatId: Long,
        id: Long,
        fileId: Int,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            date = (1_700_000_000L + id).toInt()
            isOutgoing = false
            content = tdPhotoContent(fileId)
        }

    private fun tdPhotoContent(fileId: Int): TdApi.MessagePhoto =
        TdApi.MessagePhoto().apply {
            photo =
                TdApi.Photo().apply {
                    sizes =
                        arrayOf(
                            TdApi.PhotoSize().apply {
                                type = "x"
                                photo =
                                    TdApi.File().apply {
                                        id = fileId
                                        local = TdApi.LocalFile()
                                    }
                                width = 100
                                height = 100
                            },
                        )
                }
            caption = TdApi.FormattedText("photo-$fileId", emptyArray())
        }

    private fun completedTdFile(
        fileId: Int,
        name: String,
    ): TdApi.File {
        val diskFile = File(folder.root, name).apply { writeText("payload-$fileId") }
        return TdApi.File().apply {
            id = fileId
            local =
                TdApi.LocalFile().apply {
                    path = diskFile.absolutePath
                    isDownloadingCompleted = true
                    canBeDownloaded = true
                }
        }
    }

    @Test
    fun evictingChatThroughApplyLiveMessageRetentionRemovesExclusiveFileIdsAndKeepsSharedAndAvatars() {
        val sharedFileId = 900_001
        val chat1ExclusiveFileId = 100_001
        val avatarFileId = 500_001
        manager.setChatsForTesting(listOf(sampleChat(1L, avatarFileId = avatarFileId)))

        var current = emptyMap<Long, List<MessageModel>>()
        for (chatIdx in 1..LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS) {
            val chatId = chatIdx.toLong()
            val msgs =
                if (chatIdx == 1) {
                    listOf(
                        sampleMessage(1L, chatId, mediaFileId = chat1ExclusiveFileId),
                        sampleMessage(2L, chatId, mediaFileId = sharedFileId),
                    )
                } else if (chatIdx == 2) {
                    listOf(
                        sampleMessage(1L, chatId, mediaFileId = 100_000 + chatIdx),
                        sampleMessage(2L, chatId, mediaFileId = sharedFileId),
                    )
                } else {
                    listOf(sampleMessage(1L, chatId, mediaFileId = 100_000 + chatIdx))
                }
            manager.fileReferenceIndex.indexMessages(chatId, msgs)
            current = manager.applyLiveMessageRetention(current, chatId, msgs)
        }

        assertEquals(setOf(1L), manager.fileReferenceIndex.chatIdsForMessageFile(chat1ExclusiveFileId))
        assertEquals(setOf(1L, 2L), manager.fileReferenceIndex.chatIdsForMessageFile(sharedFileId))

        // Adding chat 16 evicts LRU chat 1.
        val chat16Id = (LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS + 1).toLong()
        val chat16FileId = 100_016
        val chat16Msgs = listOf(sampleMessage(1L, chat16Id, mediaFileId = chat16FileId))
        manager.fileReferenceIndex.indexMessages(chat16Id, chat16Msgs)
        val afterEviction = manager.applyLiveMessageRetention(current, chat16Id, chat16Msgs)

        assertFalse("Chat 1 should be evicted", afterEviction.containsKey(1L))
        assertTrue(
            "Evicted chat's exclusive file ID must be removed from FileReferenceIndex",
            manager.fileReferenceIndex.chatIdsForMessageFile(chat1ExclusiveFileId).isEmpty(),
        )
        assertEquals(
            "Shared file ID must remain indexed for resident chat 2 only",
            setOf(2L),
            manager.fileReferenceIndex.chatIdsForMessageFile(sharedFileId),
        )
        assertEquals(setOf(chat16Id), manager.fileReferenceIndex.chatIdsForMessageFile(chat16FileId))
        assertEquals(
            "Chat avatar index must remain untouched when rebuilding message index",
            setOf(1L),
            manager.fileReferenceIndex.chatIdsForAvatar(avatarFileId),
        )
    }

    @Test
    fun closingChatWithMoreThanInactiveLimitRemovesTrimmedFileIdsAndPreservesRetainedUpdateDelivery() {
        val chatId = 42L
        manager.openChat(chatId)
        val totalMessages = LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT + 30
        val messages =
            (1..totalMessages).map { i ->
                sampleMessage(
                    id = i.toLong(),
                    chatId = chatId,
                    mediaFileId = 20_000 + i,
                    linkPreviewPhotoFileId = 30_000 + i,
                    paidMediaFileIds = listOf(40_000 + i),
                )
            }
        manager.setMessagesForTesting(mapOf(chatId to messages))
        assertEquals(totalMessages * 3, manager.fileReferenceIndex.messageFileEntryCount())

        manager.closeChat(chatId)

        val retainedCount = LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT
        assertEquals(retainedCount, manager.messages.value.getValue(chatId).size)
        assertEquals(retainedCount * 3, manager.fileReferenceIndex.messageFileEntryCount())

        // Trimmed oldest message (id = 1) must be gone from index.
        assertTrue(manager.fileReferenceIndex.chatIdsForMessageFile(20_001).isEmpty())
        assertTrue(manager.fileReferenceIndex.chatIdsForMessageFile(30_001).isEmpty())
        assertTrue(manager.fileReferenceIndex.chatIdsForMessageFile(40_001).isEmpty())

        // Retained newest message (id = totalMessages) must still receive UpdateFile updates.
        val keptMediaFile = completedTdFile(20_000 + totalMessages, "kept_media.jpg")
        val keptPreviewFile = completedTdFile(30_000 + totalMessages, "kept_preview.jpg")
        val keptPaidFile = completedTdFile(40_000 + totalMessages, "kept_paid.jpg")
        manager.onResult(TdApi.UpdateFile(keptMediaFile))
        manager.onResult(TdApi.UpdateFile(keptPreviewFile))
        manager.onResult(TdApi.UpdateFile(keptPaidFile))

        val newest = manager.messages.value.getValue(chatId).last()
        assertEquals(keptMediaFile.local.path, newest.mediaFilePath)
        assertEquals(keptPreviewFile.local.path, newest.linkPreview?.photoFilePath)
        assertEquals(keptPaidFile.local.path, newest.paidMediaItems.single().filePath)
    }

    @Test
    @Suppress("DEPRECATION")
    fun onTrimMemoryRebuildsIndexForRunningLowAndCriticalLevels() {
        val openChatId = 1L
        val inactiveChatId = 2L
        manager.openChat(openChatId)

        val openMessageCount = LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT + 20
        val openMsgs = (1..openMessageCount).map { i -> sampleMessage(i.toLong(), openChatId, mediaFileId = 50_000 + i) }
        val inactiveMsgs = (1..10).map { i -> sampleMessage(i.toLong(), inactiveChatId, mediaFileId = 60_000 + i) }
        manager.setMessagesForTesting(mapOf(openChatId to openMsgs, inactiveChatId to inactiveMsgs))

        // TRIM_MEMORY_RUNNING_LOW drops inactive chats, keeps full open chat.
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(setOf(openChatId), manager.messages.value.keys)
        assertTrue(manager.fileReferenceIndex.chatIdsForMessageFile(60_001).isEmpty())
        assertEquals(setOf(openChatId), manager.fileReferenceIndex.chatIdsForMessageFile(50_001))
        assertEquals(openMessageCount, manager.fileReferenceIndex.messageFileEntryCount())

        // TRIM_MEMORY_RUNNING_CRITICAL also trims open chat to INACTIVE_CHAT_MESSAGE_LIMIT.
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, manager.messages.value.getValue(openChatId).size)
        assertTrue(
            "Trimmed open-chat message file ID must be removed on critical trim",
            manager.fileReferenceIndex.chatIdsForMessageFile(50_001).isEmpty(),
        )
        assertEquals(
            setOf(openChatId),
            manager.fileReferenceIndex.chatIdsForMessageFile(50_000 + openMessageCount),
        )
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, manager.fileReferenceIndex.messageFileEntryCount())
    }

    @Test
    fun repeatedDeletionsAndContentEditsTriggerCompactionAtSizeCap() {
        val chatId = 7L
        val threshold = FileReferenceIndex.DEFAULT_MESSAGE_FILE_COMPACTION_THRESHOLD
        manager.openChat(chatId)
        manager.setMessagesForTesting(mapOf(chatId to listOf(sampleMessage(1L, chatId, mediaFileId = 70_001))))

        // Replace message content across > threshold unique file IDs.
        val totalEdits = threshold + 25
        for (i in 2..totalEdits) {
            manager.onResult(
                TdApi.UpdateMessageContent().apply {
                    this.chatId = chatId
                    messageId = 1L
                    newContent = tdPhotoContent(70_000 + i)
                },
            )
        }

        assertTrue(
            "Index size (${manager.fileReferenceIndex.messageFileEntryCount()}) must be compacted below cap $threshold",
            manager.fileReferenceIndex.messageFileEntryCount() <= threshold,
        )
        assertTrue(
            "Stale replaced file ID must be removed after compaction",
            manager.fileReferenceIndex.chatIdsForMessageFile(70_001).isEmpty(),
        )
        val latestFileId = 70_000 + totalEdits
        assertEquals(setOf(chatId), manager.fileReferenceIndex.chatIdsForMessageFile(latestFileId))

        // Verify UpdateFile still delivers to the resident edited message.
        val latestFile = completedTdFile(latestFileId, "edited_latest.jpg")
        manager.onResult(TdApi.UpdateFile(latestFile))
        assertEquals(latestFile.local.path, manager.messages.value.getValue(chatId).single().mediaFilePath)

        // Now push stale entries above threshold and delete a message via UpdateDeleteMessages.
        for (staleId in 1..(threshold + 10)) {
            manager.fileReferenceIndex.indexMessageFileIds(chatId = chatId, mediaFileId = 800_000 + staleId)
        }
        assertTrue(manager.fileReferenceIndex.messageFileEntryCount() > threshold)

        manager.onResult(
            TdApi.UpdateDeleteMessages().apply {
                this.chatId = chatId
                messageIds = longArrayOf(1L)
                isPermanent = true
                fromCache = false
            },
        )
        assertEquals(
            "Permanent deletion over compaction threshold must compact index to empty resident set",
            0,
            manager.fileReferenceIndex.messageFileEntryCount(),
        )
    }

    @Test
    fun activeChatAtMessageCapDoesNotRebuildEveryAppendUntilThreshold() {
        val chatId = 99L
        val threshold = FileReferenceIndex.DEFAULT_MESSAGE_FILE_COMPACTION_THRESHOLD
        manager.openChat(chatId)

        val initialCount = LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT
        val initialBatch = (1L..initialCount.toLong()).map { id -> tdPhotoMessage(chatId, id, fileId = 100_000 + id.toInt()) }
        manager.handleMessagesListForTesting(initialBatch.reversed().toTypedArray())
        assertEquals(initialCount, manager.fileReferenceIndex.messageFileEntryCount())

        // Append 10 more messages at the 250-message cap: stale entries stay until threshold (no per-append rebuild).
        for (offset in 1..10) {
            val id = initialCount.toLong() + offset
            manager.handleIncomingMessageForTesting(tdPhotoMessage(chatId, id, fileId = 100_000 + id.toInt()))
        }
        assertEquals(
            "Appending at active chat cap must not rebuild on every message",
            initialCount + 10,
            manager.fileReferenceIndex.messageFileEntryCount(),
        )
        assertEquals(setOf(chatId), manager.fileReferenceIndex.chatIdsForMessageFile(100_001))

        // Crossing the compaction threshold compacts back down to the active chat's 250 resident messages.
        var nextId = initialCount + 11
        while (manager.fileReferenceIndex.messageFileEntryCount() <= threshold) {
            manager.handleIncomingMessageForTesting(tdPhotoMessage(chatId, nextId.toLong(), fileId = 100_000 + nextId))
            nextId++
            if (manager.fileReferenceIndex.messageFileEntryCount() == initialCount) {
                break
            }
        }
        assertEquals(initialCount, manager.fileReferenceIndex.messageFileEntryCount())
        assertTrue(manager.fileReferenceIndex.chatIdsForMessageFile(100_001).isEmpty())
    }

    @Test
    fun stressCycling120ChatsThroughApplyLiveMessageRetentionKeepsIndexFlatAndBounded() {
        val totalChats = 120
        val messagesPerChat = 20
        var current = emptyMap<Long, List<MessageModel>>()
        var peakIndexEntries = 0
        var fileSeq = 1

        for (c in 1..totalChats) {
            val chatId = c.toLong()
            val msgs =
                (1L..messagesPerChat.toLong()).map { msgId ->
                    sampleMessage(id = msgId, chatId = chatId, mediaFileId = 500_000 + fileSeq++)
                }
            manager.fileReferenceIndex.indexMessages(chatId, msgs)
            current = manager.applyLiveMessageRetention(current, chatId, msgs)
            peakIndexEntries = maxOf(peakIndexEntries, manager.fileReferenceIndex.messageFileEntryCount())
        }

        val expectedResidentEntries = LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS * messagesPerChat
        val finalEntries = manager.fileReferenceIndex.messageFileEntryCount()

        println(
            "FileReferenceIndexCompaction stress ($totalChats chats x $messagesPerChat msgs): " +
                "finalEntries=$finalEntries peakEntries=$peakIndexEntries expectedResident=$expectedResidentEntries",
        )

        assertEquals(expectedResidentEntries, finalEntries)
        assertTrue(
            "Peak index entries ($peakIndexEntries) must stay bounded near $expectedResidentEntries",
            peakIndexEntries <= expectedResidentEntries + messagesPerChat,
        )
        assertTrue(
            "Old evicted chat 1 file IDs must not linger",
            manager.fileReferenceIndex.chatIdsForMessageFile(500_001).isEmpty(),
        )
        assertEquals(
            setOf(totalChats.toLong()),
            manager.fileReferenceIndex.chatIdsForMessageFile(500_000 + fileSeq - 1),
        )
    }
}
