package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.StickerItem
import com.teleflip.app.storage.FallbackMediaResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class FileUpdateFlowIndexTest {
    @Rule
    @JvmField
    val folder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var manager: TelegramManager

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)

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

        manager = TelegramManager(mockContext)
    }

    @After
    fun tearDown() {
        CustomEmojiRegistry.clear()
        FallbackMediaResolver.clearResolvedPathCache()
        FallbackMediaResolver.applicationContext = null
        FallbackMediaResolver.timeProvider = System::currentTimeMillis
        TelegramManager.resetInstanceForTesting()
    }

    private fun completedTdFile(
        fileId: Int,
        name: String,
    ): TdApi.File {
        val diskFile = folder.newFile(name)
        diskFile.writeText("payload-$fileId")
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

    private fun clearedTdFile(fileId: Int): TdApi.File =
        TdApi.File().apply {
            id = fileId
            local =
                TdApi.LocalFile().apply {
                    path = ""
                    isDownloadingCompleted = false
                    isDownloadingActive = false
                    canBeDownloaded = true
                }
        }

    private fun sampleChat(
        id: Long,
        avatarFileId: Int,
        avatarPath: String? = null,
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
            avatarPath = avatarPath,
        )

    private fun sampleMessage(
        id: Long,
        chatId: Long,
        mediaFileId: Int = 0,
        mediaFilePath: String? = null,
        linkPreview: LinkPreviewSummary? = null,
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
            mediaFilePath = mediaFilePath,
            linkPreview = linkPreview,
        )

    @Suppress("UNCHECKED_CAST")
    private fun missingPathCache(): BoundedCache<String, Any> {
        val field = FallbackMediaResolver::class.java.getDeclaredField("missingPathCache")
        field.isAccessible = true
        return field.get(FallbackMediaResolver) as BoundedCache<String, Any>
    }

    @Test
    fun fileCompletionsUpdateExactAvatarMediaLinkPreviewAndCustomEmojiTargets() {
        val sharedAvatarFileId = 5001
        val otherAvatarFileId = 5002
        val mediaFileId = 6001
        val linkPreviewFileId = 7001
        val customEmojiFileId = 8001

        manager.setChatsForTesting(
            listOf(
                sampleChat(1L, sharedAvatarFileId),
                sampleChat(2L, sharedAvatarFileId),
                sampleChat(3L, otherAvatarFileId),
            ),
        )
        manager.setMessagesForTesting(
            mapOf(
                1L to
                    listOf(
                        sampleMessage(10L, 1L, mediaFileId = mediaFileId),
                        sampleMessage(11L, 1L, mediaFileId = 9999),
                    ),
                2L to
                    listOf(
                        sampleMessage(20L, 2L, mediaFileId = mediaFileId),
                        sampleMessage(
                            21L,
                            2L,
                            linkPreview =
                                LinkPreviewSummary(
                                    url = "https://example.com",
                                    title = "Example",
                                    photoFileId = linkPreviewFileId,
                                    photoFilePath = null,
                                ),
                        ),
                    ),
            ),
        )
        CustomEmojiRegistry.registerCustomEmojiSticker(
            "ce_target_1",
            StickerItem(fileId = customEmojiFileId, emoji = "⭐", filePath = null),
        )
        CustomEmojiRegistry.registerCustomEmojiSticker(
            "ce_target_2",
            StickerItem(fileId = customEmojiFileId, emoji = "⭐", filePath = null),
        )
        CustomEmojiRegistry.registerCustomEmojiSticker(
            "ce_other",
            StickerItem(fileId = 8002, emoji = "🚀", filePath = null),
        )

        val avatarFile = completedTdFile(sharedAvatarFileId, "avatar_shared.jpg")
        val mediaFile = completedTdFile(mediaFileId, "media_shared.jpg")
        val previewFile = completedTdFile(linkPreviewFileId, "preview.jpg")
        val emojiFile = completedTdFile(customEmojiFileId, "emoji.webp")

        manager.onResult(TdApi.UpdateFile(avatarFile))
        manager.onResult(TdApi.UpdateFile(mediaFile))
        manager.onResult(TdApi.UpdateFile(previewFile))
        manager.onResult(TdApi.UpdateFile(emojiFile))
        manager.flushChatListNowForTesting()

        val chatsById = manager.chats.value.associateBy { it.id }
        assertEquals(avatarFile.local.path, chatsById.getValue(1L).avatarPath)
        assertEquals(avatarFile.local.path, chatsById.getValue(2L).avatarPath)
        assertNull(chatsById.getValue(3L).avatarPath)

        val chat1Msgs = manager.messages.value.getValue(1L).associateBy { it.id }
        val chat2Msgs = manager.messages.value.getValue(2L).associateBy { it.id }
        assertEquals(mediaFile.local.path, chat1Msgs.getValue(10L).mediaFilePath)
        assertNull(chat1Msgs.getValue(11L).mediaFilePath)
        assertEquals(mediaFile.local.path, chat2Msgs.getValue(20L).mediaFilePath)
        assertEquals(previewFile.local.path, chat2Msgs.getValue(21L).linkPreview?.photoFilePath)

        assertEquals(emojiFile.local.path, CustomEmojiRegistry.getCustomEmojiFilePath("ce_target_1"))
        assertEquals(emojiFile.local.path, CustomEmojiRegistry.getCustomEmojiFilePath("ce_target_2"))
        assertNull(CustomEmojiRegistry.getCustomEmojiFilePath("ce_other"))
    }

    @Test
    fun nonCompletedFileUpdateWithNullPathClearsIndexedPaths() {
        val avatarFile = completedTdFile(5101, "clear_avatar.jpg")
        val mediaFile = completedTdFile(6101, "clear_media.jpg")
        val previewFile = completedTdFile(7101, "clear_preview.jpg")
        val emojiFile = completedTdFile(8101, "clear_emoji.webp")

        manager.setChatsForTesting(listOf(sampleChat(1L, 5101, avatarPath = avatarFile.local.path)))
        manager.setMessagesForTesting(
            mapOf(
                1L to
                    listOf(
                        sampleMessage(
                            id = 10L,
                            chatId = 1L,
                            mediaFileId = 6101,
                            mediaFilePath = mediaFile.local.path,
                            linkPreview =
                                LinkPreviewSummary(
                                    url = "https://example.com",
                                    title = "Preview",
                                    photoFileId = 7101,
                                    photoFilePath = previewFile.local.path,
                                ),
                        ),
                    ),
            ),
        )
        CustomEmojiRegistry.registerCustomEmojiSticker(
            "ce_clear",
            StickerItem(fileId = 8101, emoji = "⚡", filePath = emojiFile.local.path),
        )

        manager.onResult(TdApi.UpdateFile(clearedTdFile(5101)))
        manager.onResult(TdApi.UpdateFile(clearedTdFile(6101)))
        manager.onResult(TdApi.UpdateFile(clearedTdFile(7101)))
        manager.onResult(TdApi.UpdateFile(clearedTdFile(8101)))
        manager.flushChatListNowForTesting()

        assertNull(manager.chats.value.first { it.id == 1L }.avatarPath)
        val msg = manager.messages.value.getValue(1L).first()
        assertNull(msg.mediaFilePath)
        assertNull(msg.linkPreview?.photoFilePath)
        assertNull(CustomEmojiRegistry.getCustomEmojiFilePath("ce_clear"))
    }

    @Test
    fun staleIndexEntriesAreLazilyPrunedAfterEvictionOrDeletion() {
        manager.setChatsForTesting(listOf(sampleChat(1L, 5201)))
        manager.setMessagesForTesting(mapOf(1L to listOf(sampleMessage(10L, 1L, mediaFileId = 6201))))

        assertEquals(setOf(1L), manager.fileReferenceIndex.chatIdsForAvatar(5201))
        assertEquals(setOf(1L), manager.fileReferenceIndex.chatIdsForMessageFile(6201))

        // Simulate eviction / deletion outside the index.
        synchronized(manager.chatMap) { manager.chatMap.remove(1L) }
        val messagesField = TelegramManager::class.java.getDeclaredField("_messages").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val messagesFlow = messagesField.get(manager) as MutableStateFlow<Map<Long, List<MessageModel>>>
        messagesFlow.value = emptyMap()

        manager.onResult(TdApi.UpdateFile(completedTdFile(5201, "pruned_avatar.jpg")))
        manager.onResult(TdApi.UpdateFile(completedTdFile(6201, "pruned_media.jpg")))

        assertTrue(manager.fileReferenceIndex.chatIdsForAvatar(5201).isEmpty())
        assertTrue(manager.fileReferenceIndex.chatIdsForMessageFile(6201).isEmpty())
    }

    @Test
    fun customEmojiLruEvictionRemovesStaleReverseIndexEntries() {
        for (i in 1..(TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT + 5)) {
            CustomEmojiRegistry.registerCustomEmojiSticker(
                "ce_lru_$i",
                StickerItem(fileId = 90_000 + i, emoji = "⭐", filePath = null),
            )
        }
        val evictedFile = completedTdFile(90_001, "evicted_emoji.webp")
        val retainedFile = completedTdFile(90_000 + TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT + 5, "retained_emoji.webp")

        CustomEmojiRegistry.updateFilePath(evictedFile.id, evictedFile.local.path)
        CustomEmojiRegistry.updateFilePath(retainedFile.id, retainedFile.local.path)

        assertNull(CustomEmojiRegistry.getCustomEmojiSticker("ce_lru_1"))
        assertEquals(
            retainedFile.local.path,
            CustomEmojiRegistry.getCustomEmojiFilePath("ce_lru_${TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT + 5}"),
        )
    }

    @Test
    fun handleFileUpdatePreservesUnrelatedFallbackMediaResolverNegativeCacheEntries() {
        var nowMs = 50_000L
        FallbackMediaResolver.timeProvider = { nowMs }

        val completedFile = File(folder.root, "completed_media.jpg")
        val unrelatedMissing = File(folder.root, "unrelated_missing.jpg")
        assertFalse(completedFile.exists())
        assertFalse(unrelatedMissing.exists())

        FallbackMediaResolver.resolvePath(null, completedFile.absolutePath)
        FallbackMediaResolver.resolvePath(null, unrelatedMissing.absolutePath)

        val negCache = missingPathCache()
        assertTrue(negCache.containsKey(completedFile.absolutePath))
        assertTrue(negCache.containsKey(unrelatedMissing.absolutePath))

        completedFile.writeText("downloaded bytes")
        val tdFile =
            TdApi.File().apply {
                id = 7777
                local =
                    TdApi.LocalFile().apply {
                        path = completedFile.absolutePath
                        isDownloadingCompleted = true
                        canBeDownloaded = true
                    }
            }

        nowMs += 1_000L
        manager.onResult(TdApi.UpdateFile(tdFile))

        assertFalse(
            "Completed file path must be invalidated from negative cache",
            negCache.containsKey(completedFile.absolutePath),
        )
        assertTrue(
            "Unrelated missing path must remain in negative cache during download bursts",
            negCache.containsKey(unrelatedMissing.absolutePath),
        )
    }

    private fun buildBenchmarkMessages(): Map<Long, List<MessageModel>> {
        val baseMessages = LinkedHashMap<Long, List<MessageModel>>(15)
        var msgSeq = 1
        for (chatIdx in 1..15) {
            val count = if (chatIdx == 1) 250 else 50
            baseMessages[chatIdx.toLong()] =
                (1..count).map {
                    val idx = msgSeq++
                    val preview =
                        if (idx % 10 == 0) {
                            LinkPreviewSummary(
                                url = "https://example.com/$idx",
                                title = "Link $idx",
                                photoFileId = 40_000 + idx,
                                photoFilePath = null,
                            )
                        } else {
                            null
                        }
                    sampleMessage(
                        id = idx.toLong(),
                        chatId = chatIdx.toLong(),
                        mediaFileId = 30_000 + idx,
                        linkPreview = preview,
                    )
                }
        }
        return baseMessages
    }

    private fun createFastBenchmarkContext(): Context {
        val fastPrefs =
            object : SharedPreferences {
                override fun getAll(): MutableMap<String, *> = mutableMapOf<String, Any>()

                override fun getString(
                    key: String?,
                    defValue: String?,
                ): String? = defValue

                override fun getStringSet(
                    key: String?,
                    defValues: MutableSet<String>?,
                ): MutableSet<String>? = defValues

                override fun getInt(
                    key: String?,
                    defValue: Int,
                ): Int = defValue

                override fun getLong(
                    key: String?,
                    defValue: Long,
                ): Long = defValue

                override fun getFloat(
                    key: String?,
                    defValue: Float,
                ): Float = defValue

                override fun getBoolean(
                    key: String?,
                    defValue: Boolean,
                ): Boolean = defValue

                override fun contains(key: String?): Boolean = false

                override fun edit(): SharedPreferences.Editor = mockEditor

                override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

                override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
            }
        return object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(
                name: String?,
                mode: Int,
            ): SharedPreferences = fastPrefs
        }
    }

    private fun runLinearBaseline(
        baseChats: List<ChatModel>,
        baseMessages: Map<Long, List<MessageModel>>,
        completionFiles: List<TdApi.File>,
        emojiCount: Int,
        iterations: Int,
    ): Long {
        val linearEmoji = BoundedCache<String, StickerItem>(emojiCount)
        for (i in 1..emojiCount) {
            linearEmoji["bench_emoji_$i"] = StickerItem(fileId = 20_000 + i, emoji = "⭐", filePath = null)
        }
        val linearPending = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        val linearChatMap = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        baseChats.forEach { linearChatMap[it.id] = it }
        val linearMessages = MutableStateFlow(baseMessages)

        val startNs = System.nanoTime()
        repeat(iterations) { iter ->
            val suffix = "_$iter"
            for (file in completionFiles) {
                val path = file.local.path + suffix
                linearEmoji.replaceAll { _, item -> if (item.fileId == file.id) item.copy(filePath = path) else item }
                synchronized(linearPending) {
                    linearPending.replaceAll { _, chat ->
                        if (chat.avatarFileId == file.id) chat.copy(avatarPath = path) else chat
                    }
                }
                synchronized(linearChatMap) {
                    for ((id, chat) in linearChatMap) {
                        if (chat.avatarFileId == file.id && chat.avatarPath != path) {
                            linearChatMap[id] = chat.copy(avatarPath = path)
                        }
                    }
                }
                applyLinearMessageScan(linearMessages, file.id, path)
            }
        }
        return System.nanoTime() - startNs
    }

    private fun applyLinearMessageScan(
        messagesFlow: MutableStateFlow<Map<Long, List<MessageModel>>>,
        fileId: Int,
        path: String,
    ) {
        messagesFlow.update { current ->
            fun matches(m: MessageModel) =
                (m.mediaFileId == fileId && m.mediaFilePath != path) ||
                    (m.linkPreview?.photoFileId == fileId && m.linkPreview?.photoFilePath != path)
            if (current.values.none { list -> list.any(::matches) }) {
                current
            } else {
                current.mapValues { (_, list) ->
                    if (list.none(::matches)) {
                        list
                    } else {
                        list.map { m ->
                            if (!matches(m)) {
                                m
                            } else {
                                m.copy(
                                    mediaFilePath = if (m.mediaFileId == fileId) path else m.mediaFilePath,
                                    linkPreview =
                                        m.linkPreview?.let { lp ->
                                            if (lp.photoFileId == fileId) lp.copy(photoFilePath = path) else lp
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun runIndexedFlow(
        baseChats: List<ChatModel>,
        baseMessages: Map<Long, List<MessageModel>>,
        completionFiles: List<TdApi.File>,
        emojiCount: Int,
        iterations: Int,
    ): Long {
        CustomEmojiRegistry.clear()
        for (i in 1..emojiCount) {
            CustomEmojiRegistry.registerCustomEmojiSticker(
                "bench_emoji_$i",
                StickerItem(fileId = 20_000 + i, emoji = "⭐", filePath = null),
            )
        }
        val index = FileReferenceIndex()
        index.replaceChats(baseChats)
        index.replaceMessages(baseMessages)
        val indexedPending = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        val indexedChatMap = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        baseChats.forEach { indexedChatMap[it.id] = it }
        val indexedMessages = MutableStateFlow(baseMessages)

        var currentSuffix = ""
        val flow =
            FileUpdateFlow(
                context = createFastBenchmarkContext(),
                tag = "Bench",
                scope = CoroutineScope(Dispatchers.Unconfined),
                avatarDownloadsInFlight = ConcurrentHashMap.newKeySet(),
                fileUpdateListeners = CopyOnWriteArrayList(),
                pausedDownloadIds = ConcurrentHashMap.newKeySet(),
                downloadedFilePaths = BoundedCache(TelegramManager.DOWNLOADED_PATH_CACHE_LIMIT),
                downloadProgressSizes = ConcurrentHashMap(),
                lastProgressEmittedAtMs = ConcurrentHashMap(),
                lastProgressEmittedPercent = ConcurrentHashMap(),
                downloadProgress = MutableStateFlow(emptyMap()),
                fileDownloadWaiters = ConcurrentHashMap(),
                updateCustomEmojiFilePath = { fileId, path -> CustomEmojiRegistry.updateFilePath(fileId, path) },
                fileReferenceIndex = index,
                pendingChats = indexedPending,
                chatMap = indexedChatMap,
                scheduleChatListFlush = {},
                messages = indexedMessages,
                localFilePath = { f -> f.local.path + currentSuffix },
                clearPendingDownload = {},
            )

        val startNs = System.nanoTime()
        repeat(iterations) { iter ->
            currentSuffix = "_$iter"
            for (file in completionFiles) {
                flow.handleFileUpdate(file)
            }
        }
        return System.nanoTime() - startNs
    }

    @Test
    fun benchmark200Chats512CustomEmoji950Messages100CompletionsShowsSpeedup() {
        val chatCount = 200
        val emojiCount = TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT
        val completionCount = 100

        val baseChats = (1..chatCount).map { i -> sampleChat(id = i.toLong(), avatarFileId = 10_000 + i) }
        val baseMessages = buildBenchmarkMessages()
        assertEquals(950, baseMessages.values.sumOf { it.size })

        val completionFiles =
            (0 until completionCount).map { i ->
                val fileId =
                    when (i % 4) {
                        0 -> 10_001 + (i / 4)
                        1 -> 30_001 + (i / 4) * 10
                        2 -> 40_010 + (i / 4) * 10
                        else -> 20_001 + (i / 4)
                    }
                completedTdFile(fileId, "bench_file_$i.bin")
            }

        // Warm up JIT on both paths.
        runLinearBaseline(baseChats, baseMessages, completionFiles, emojiCount, iterations = 2)
        runIndexedFlow(baseChats, baseMessages, completionFiles, emojiCount, iterations = 2)

        val measuredIterations = 10
        val beforeNs = runLinearBaseline(baseChats, baseMessages, completionFiles, emojiCount, measuredIterations)
        val afterNs = runIndexedFlow(baseChats, baseMessages, completionFiles, emojiCount, measuredIterations)

        val beforeMs = beforeNs / 1_000_000.0
        val afterMs = afterNs / 1_000_000.0
        val speedup = beforeMs / afterMs.coerceAtLeast(0.001)
        println(
            "FileUpdateFlowIndex benchmark (200 chats, 512 emoji, 950 messages, 100 completions x $measuredIterations): " +
                "before=${"%.2f".format(beforeMs)}ms -> after=${"%.2f".format(afterMs)}ms " +
                "(${"%.2f".format(speedup)}x speedup)",
        )

        assertTrue(
            "Expected indexed FileUpdateFlow (${"%.2f".format(afterMs)}ms) to be faster than linear baseline (${"%.2f".format(beforeMs)}ms)",
            afterNs < beforeNs,
        )
    }
}
