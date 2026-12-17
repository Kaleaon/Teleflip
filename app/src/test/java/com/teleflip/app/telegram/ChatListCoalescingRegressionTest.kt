package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.util.concurrent.atomic.AtomicInteger

class ChatListCoalescingRegressionTest {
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

        manager = TelegramManager(mockContext)
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

    private fun seedChats(count: Int) {
        val chats =
            (1..count).map { i ->
                ChatModel(
                    id = i.toLong(),
                    title = "Chat $i",
                    lastMessage = "Initial $i",
                    time = "10:00",
                    unreadCount = 0,
                    chatType = ChatType.DIRECT,
                    avatarLetters = "C",
                    lastMessageDate = 1_700_000_000L + i,
                    lastMessageId = 100L,
                    avatarFileId = 10_000 + i,
                )
            }
        manager.setChatsForTesting(chats)
        manager.resetSortChatListInvocationCountForTesting()
    }

    private fun seedSupergroupChats(count: Int) {
        for (i in 1..count) {
            val tdChat =
                TdApi.Chat().apply {
                    id = i.toLong()
                    title = "Group $i"
                    type = TdApi.ChatTypeSupergroup(20_000L + i, false)
                }
            manager.addOrUpdateChatForTesting(tdChat)
        }
        manager.flushChatListNowForTesting()
        Thread.sleep(180)
        manager.resetSortChatListInvocationCountForTesting()
    }

    private fun modelMessage(
        chatId: Long,
        id: Long,
        text: String,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = text,
            time = "10:05",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.NONE,
        )

    private fun completedAvatarFile(
        fileId: Int,
        name: String,
    ): TdApi.File {
        val diskFile = folder.newFile(name)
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

    private fun collectEmissions(): Pair<AtomicInteger, Job> {
        val count = AtomicInteger(0)
        val job =
            CoroutineScope(Dispatchers.Unconfined).launch {
                manager.chats.drop(1).collect {
                    count.incrementAndGet()
                }
            }
        return count to job
    }

    @Test
    fun burstAppendMessageCoalescesToSingleEmissionAndSortsOnce() {
        seedChats(20)
        val (emissions, job) = collectEmissions()
        try {
            for (i in 1..20) {
                manager.appendMessageForTesting(i.toLong(), modelMessage(i.toLong(), 200L + i, "Burst $i"))
            }
            assertEquals("appendMessage must not write directly to _chats.value", 0, emissions.get())
            assertEquals(
                "Messages flow must still update immediately for open chats",
                "Burst 20",
                manager.messages.value[20L]?.lastOrNull()?.text,
            )

            Thread.sleep(250)
            assertEquals("20 burst messages in one 120ms window must emit once", 1, emissions.get())
            assertEquals("sortChatList must run once for the coalesced window", 1, manager.sortChatListInvocationCountForTesting())
            assertEquals("Burst 15", manager.chats.value.first { it.id == 15L }.lastMessage)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun burstAvatarFileUpdatesCoalesceWithoutSorting() {
        seedChats(20)
        val files = (1..20).map { i -> completedAvatarFile(10_000 + i, "avatar_$i.jpg") }
        val (emissions, job) = collectEmissions()
        try {
            for (file in files) {
                manager.onResult(TdApi.UpdateFile(file))
            }
            assertEquals("handleFileUpdate must not write directly to _chats.value", 0, emissions.get())

            Thread.sleep(250)
            assertEquals("20 burst avatar downloads must emit once", 1, emissions.get())
            assertEquals("Display-only avatar updates must skip sortChatList", 0, manager.sortChatListInvocationCountForTesting())
            assertEquals(files[9].local.path, manager.chats.value.first { it.id == 10L }.avatarPath)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun burstChatActionsCoalesceWithoutSortingWhileChatActionsStayImmediate() {
        seedChats(20)
        val (emissions, job) = collectEmissions()
        try {
            for (i in 1..20) {
                manager.onResult(
                    TdApi.UpdateChatAction(
                        i.toLong(),
                        null,
                        TdApi.MessageSenderUser(500L + i),
                        TdApi.ChatActionTyping(),
                    ),
                )
            }
            assertEquals("chatActionFlow must not write directly to _chats.value", 0, emissions.get())
            assertEquals("typing…", manager.chatActions.value[20L])

            Thread.sleep(250)
            assertEquals("20 burst typing updates must emit once", 1, emissions.get())
            assertEquals("Display-only typing updates must skip sortChatList", 0, manager.sortChatListInvocationCountForTesting())
            assertEquals("typing…", manager.chats.value.first { it.id == 12L }.activeChatAction)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun burstSupergroupForumUpdatesCoalesceWithoutSorting() {
        seedSupergroupChats(20)
        val (emissions, job) = collectEmissions()
        try {
            for (i in 1..20) {
                val sg =
                    TdApi.Supergroup().apply {
                        id = 20_000L + i
                        isForum = true
                        isChannel = false
                    }
                manager.onResult(TdApi.UpdateSupergroup(sg))
            }
            assertEquals("applySupergroupForumState must not write directly to _chats.value", 0, emissions.get())

            Thread.sleep(250)
            assertEquals("20 burst supergroup forum updates must emit once", 1, emissions.get())
            assertEquals("Display-only forum updates must skip sortChatList", 0, manager.sortChatListInvocationCountForTesting())
            assertTrue(manager.chats.value.first { it.id == 20L }.isForum)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun unchangedSupergroupAndOlderMessageEmitZeroChatListUpdates() {
        seedSupergroupChats(1)
        val initialForum =
            TdApi.Supergroup().apply {
                id = 20_001L
                isForum = true
                isChannel = false
            }
        manager.onResult(TdApi.UpdateSupergroup(initialForum))
        manager.flushChatListNowForTesting()
        Thread.sleep(180)

        manager.appendMessageForTesting(1L, modelMessage(1L, 100L, "Newest"))
        manager.flushChatListNowForTesting()
        Thread.sleep(180)
        manager.resetSortChatListInvocationCountForTesting()

        val (emissions, job) = collectEmissions()
        try {
            repeat(10) {
                manager.onResult(TdApi.UpdateSupergroup(initialForum))
            }
            manager.appendMessageForTesting(1L, modelMessage(1L, 50L, "Older-50"))
            manager.appendMessageForTesting(1L, modelMessage(1L, 99L, "Older-99"))

            Thread.sleep(250)
            assertEquals("Unchanged supergroup and older messages must emit zero _chats updates", 0, emissions.get())
            assertEquals(0, manager.sortChatListInvocationCountForTesting())
            assertTrue(
                "Older messages must still be appended to messages flow immediately",
                manager.messages.value[1L].orEmpty().any { it.id == 50L },
            )
            assertEquals("Newest", manager.chats.value.first { it.id == 1L }.lastMessage)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun coalescedMessageAppendPreservesExactSortOrder() {
        val pinned = ChatModel(1L, "Pinned", "old", "09:00", 0, ChatType.DIRECT, "P", isPinned = true, order = 10L, lastMessageDate = 100L, lastMessageId = 10L)
        val highOrder = ChatModel(2L, "HighOrder", "old", "09:00", 0, ChatType.DIRECT, "H", order = 500L, lastMessageDate = 200L, lastMessageId = 10L)
        val active = ChatModel(3L, "Active", "old", "09:00", 0, ChatType.DIRECT, "A", order = 100L, lastMessageDate = 150L, lastMessageId = 10L)
        val idle = ChatModel(4L, "Idle", "old", "09:00", 0, ChatType.DIRECT, "I", order = 100L, lastMessageDate = 200L, lastMessageId = 10L)
        manager.setChatsForTesting(listOf(idle, active, highOrder, pinned))
        manager.resetSortChatListInvocationCountForTesting()

        manager.appendMessageForTesting(3L, modelMessage(3L, 20L, "Fresh message"))
        Thread.sleep(250)

        val orderedIds = manager.chats.value.map { it.id }
        assertEquals(listOf(1L, 2L, 3L, 4L), orderedIds)
        assertEquals(1, manager.sortChatListInvocationCountForTesting())
    }

    private data class BenchmarkMetrics(
        val emissions: Int,
        val sorts: Int,
        val elapsedMs: Double,
    )

    private fun runUncoalescedBaseline(
        chatCount: Int,
        avatarFiles: List<TdApi.File>,
    ): BenchmarkMetrics {
        val baselineChatMap = LinkedHashMap<Long, ChatModel>(chatCount)
        val baselineChats = MutableStateFlow<List<ChatModel>>(emptyList())
        for (i in 1..chatCount) {
            baselineChatMap[i.toLong()] =
                ChatModel(
                    id = i.toLong(),
                    title = "Bench $i",
                    lastMessage = "Init",
                    time = "09:00",
                    unreadCount = 0,
                    chatType = ChatType.GROUP,
                    avatarLetters = "B",
                    lastMessageDate = 1_700_000_000L + i,
                    lastMessageId = 100L,
                    avatarFileId = 30_000 + i,
                    isForum = i > 5,
                )
        }
        baselineChats.value = baselineChatMap.values.toList()
        var emissions = 0
        var sorts = 0
        val startNs = System.nanoTime()
        for (i in 1..15) {
            val chat = baselineChatMap.getValue(i.toLong())
            baselineChatMap[i.toLong()] = chat.copy(lastMessage = "Msg $i", lastMessageId = 200L + i)
            val sorted = manager.sortChatList(baselineChatMap.values.toList())
            sorts++
            baselineChatMap.clear()
            sorted.forEach { baselineChatMap[it.id] = it }
            baselineChats.value = baselineChatMap.values.toList()
            emissions++
        }
        for (i in 1..15) {
            val chat = baselineChatMap.getValue(i.toLong())
            baselineChatMap[i.toLong()] = chat.copy(avatarPath = avatarFiles[i - 1].local.path)
            baselineChats.value = baselineChatMap.values.toList()
            emissions++
        }
        for (i in 16..25) {
            val chat = baselineChatMap.getValue(i.toLong())
            baselineChatMap[i.toLong()] = chat.copy(activeChatAction = "typing…")
            baselineChats.value = baselineChatMap.values.toList()
            emissions++
        }
        for (i in 1..10) {
            val id = i.toLong()
            baselineChatMap[id]?.let { baselineChatMap[id] = it.copy(isForum = true) }
            baselineChats.value = baselineChats.value.map { if (it.id == id) it.copy(isForum = true) else it }
            emissions++
        }
        return BenchmarkMetrics(emissions, sorts, (System.nanoTime() - startNs) / 1_000_000.0)
    }

    private fun seedBenchmarkManager(chatCount: Int) {
        for (i in 1..chatCount) {
            val tdChat =
                TdApi.Chat().apply {
                    id = i.toLong()
                    title = "Bench $i"
                    type = TdApi.ChatTypeSupergroup(40_000L + i, false)
                    photo =
                        TdApi.ChatPhotoInfo().apply {
                            small =
                                TdApi.File().apply {
                                    id = 30_000 + i
                                    local = TdApi.LocalFile()
                                }
                        }
                }
            manager.addOrUpdateChatForTesting(tdChat)
        }
        manager.flushChatListNowForTesting()
        Thread.sleep(180)
        for (i in 6..10) {
            manager.onResult(
                TdApi.UpdateSupergroup(
                    TdApi.Supergroup().apply {
                        id = 40_000L + i
                        isForum = true
                        isChannel = false
                    },
                ),
            )
        }
        manager.flushChatListNowForTesting()
        Thread.sleep(180)
        manager.resetSortChatListInvocationCountForTesting()
    }

    @Test
    fun benchmark200ChatsAnd50RapidMixedUpdatesMeasuresReduction() {
        val chatCount = 200
        val avatarFiles = (1..15).map { i -> completedAvatarFile(30_000 + i, "bench_avatar_$i.jpg") }
        val baseline = runUncoalescedBaseline(chatCount, avatarFiles)
        seedBenchmarkManager(chatCount)

        val (coalescedEmissions, job) = collectEmissions()
        try {
            val coalescedStartNs = System.nanoTime()
            for (i in 1..15) {
                manager.appendMessageForTesting(i.toLong(), modelMessage(i.toLong(), 200L + i, "Msg $i"))
            }
            for (file in avatarFiles) {
                manager.onResult(TdApi.UpdateFile(file))
            }
            for (i in 16..25) {
                manager.onResult(
                    TdApi.UpdateChatAction(
                        i.toLong(),
                        null,
                        TdApi.MessageSenderUser(800L + i),
                        TdApi.ChatActionTyping(),
                    ),
                )
            }
            for (i in 1..10) {
                manager.onResult(
                    TdApi.UpdateSupergroup(
                        TdApi.Supergroup().apply {
                            id = 40_000L + i
                            isForum = true
                            isChannel = false
                        },
                    ),
                )
            }
            val dispatchElapsedMs = (System.nanoTime() - coalescedStartNs) / 1_000_000.0
            Thread.sleep(250)
            val coalescedSorts = manager.sortChatListInvocationCountForTesting()
            val afterEmissions = coalescedEmissions.get()

            println(
                "ChatListCoalescing benchmark (200 chats, 50 mixed updates): " +
                    "before[emissions=${baseline.emissions}, sorts=${baseline.sorts}, " +
                    "elapsedMs=${"%.2f".format(baseline.elapsedMs)}] -> " +
                    "after[emissions=$afterEmissions, sorts=$coalescedSorts, " +
                    "dispatchMs=${"%.2f".format(dispatchElapsedMs)}]",
            )

            assertEquals(50, baseline.emissions)
            assertEquals(15, baseline.sorts)
            assertTrue("Expected <= 2 coalesced emissions, got $afterEmissions", afterEmissions in 1..2)
            assertTrue("Expected <= 2 coalesced sorts, got $coalescedSorts", coalescedSorts in 1..2)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun burstNonSortingTdlibUpdatesCoalesceToSingleEmissionWithoutSorting() {
        val chats =
            (1..20).map { i ->
                ChatModel(
                    id = i.toLong(),
                    title = "Chat $i",
                    lastMessage = "Initial $i",
                    time = "10:00",
                    unreadCount = 0,
                    chatType = ChatType.GROUP,
                    avatarLetters = "C",
                    lastMessageDate = 1_700_000_000L + i,
                    lastMessageId = 100L,
                    isForum = i == 5,
                    activeTopicId = if (i == 5) 77L else 0L,
                    activeTopicName = if (i == 5) "Old Topic" else "",
                )
            }
        manager.setChatsForTesting(chats)
        manager.forumTopicsCache[5L] = listOf(ForumTopicModel(77L, "Old Topic", 0, "💬"))
        manager.resetSortChatListInvocationCountForTesting()

        val (emissions, job) = collectEmissions()
        try {
            manager.onResult(TdApi.UpdateChatIsMarkedAsUnread(1L, true))
            manager.onResult(
                TdApi.UpdateMessageIsPinned().apply {
                    chatId = 2L
                    messageId = 500L
                    isPinned = true
                },
            )
            manager.onResult(TdApi.UpdateChatTitle(3L, "Renamed 3"))
            manager.onResult(TdApi.UpdateChatMessageAutoDeleteTime(4L, 3600))
            manager.onResult(
                TdApi.UpdateForumTopicInfo(
                    TdApi.ForumTopicInfo().apply {
                        chatId = 5L
                        forumTopicId = 77
                        name = "Renamed Topic"
                        isHidden = false
                    },
                ),
            )
            manager.onResult(
                TdApi.UpdateChatNotificationSettings(
                    6L,
                    TdApi.ChatNotificationSettings().apply {
                        useDefaultMuteFor = false
                        muteFor = 3600
                    },
                ),
            )

            assertEquals("Burst updates must not write directly to _chats.value", 0, emissions.get())

            Thread.sleep(250)
            assertEquals("Burst of 6 TDLib update types must coalesce into 1 emission", 1, emissions.get())
            assertEquals("Non-sorting updates must skip sortChatList", 0, manager.sortChatListInvocationCountForTesting())

            val byId = manager.chats.value.associateBy { it.id }
            assertTrue(byId.getValue(1L).isMarkedUnread)
            assertEquals(listOf(500L), byId.getValue(2L).getEffectivePinnedMessageIds())
            assertEquals("Renamed 3", byId.getValue(3L).title)
            assertEquals(3600, byId.getValue(4L).selfDestructTimerSec)
            assertEquals("Renamed Topic", byId.getValue(5L).activeTopicName)
            assertTrue(byId.getValue(6L).isMuted)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun noOpScopeNotificationAndUnmatchedForumTopicEmitZeroChatListUpdates() {
        val chats =
            (1..5).map { i ->
                ChatModel(
                    id = i.toLong(),
                    title = "Group $i",
                    lastMessage = "Initial $i",
                    time = "10:00",
                    unreadCount = 0,
                    chatType = ChatType.GROUP,
                    avatarLetters = "G",
                    isMuted = false,
                    isForum = i == 1,
                    activeTopicId = if (i == 1) 10L else 0L,
                    activeTopicName = if (i == 1) "Active Topic" else "",
                )
            }
        manager.setChatsForTesting(chats)
        for (i in 1..5) {
            manager.chatNotificationSettingsCache[i.toLong()] =
                TdApi.ChatNotificationSettings().apply {
                    useDefaultMuteFor = true
                    muteFor = 0
                }
        }
        manager.forumTopicsCache[1L] =
            listOf(
                ForumTopicModel(10L, "Active Topic", 0, "💬"),
                ForumTopicModel(20L, "Other Topic", 0, "💬"),
            )
        manager.resetSortChatListInvocationCountForTesting()

        val (emissions, job) = collectEmissions()
        try {
            manager.handleScopeNotificationSettingsUpdated(
                TdApi.NotificationSettingsScopeGroupChats(),
                TdApi.ScopeNotificationSettings().apply {
                    muteFor = 0
                    showPreview = true
                },
            )
            manager.onResult(
                TdApi.UpdateForumTopicInfo(
                    TdApi.ForumTopicInfo().apply {
                        chatId = 1L
                        forumTopicId = 20
                        name = "Unmatched Topic Renamed"
                        isHidden = false
                    },
                ),
            )
            manager.onResult(
                TdApi.UpdateForumTopicInfo(
                    TdApi.ForumTopicInfo().apply {
                        chatId = 1L
                        forumTopicId = 10
                        name = "Active Topic"
                        isHidden = false
                    },
                ),
            )

            Thread.sleep(250)
            assertEquals("No-op mute scope and unmatched/unchanged forum topic must emit 0 times", 0, emissions.get())
            assertEquals(0, manager.sortChatListInvocationCountForTesting())
        } finally {
            job.cancel()
        }
    }

    @Test
    fun editMessageCaptionUpdatesChatMapAndSurvivesSubsequentFlush() {
        val chatId = 10L
        val chat =
            ChatModel(
                id = chatId,
                title = "Photo Chat",
                lastMessage = "Old caption",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "PC",
            )
        val photoMsg =
            MessageModel(
                id = 901L,
                chatId = chatId,
                senderName = "You",
                text = "",
                time = "10:01",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Old caption",
            )
        manager.setChatsForTesting(listOf(chat))
        manager.setMessagesForTesting(mapOf(chatId to listOf(photoMsg)))

        manager.editMessageCaption(chatId, 901L, "New edited caption")

        assertEquals("chatMap must reflect edited caption immediately", "New edited caption", manager.chatMap[chatId]?.lastMessage)
        manager.flushChatListNowForTesting()
        assertEquals("New edited caption", manager.chats.value.first { it.id == chatId }.lastMessage)

        // A subsequent coalesced flush must retain the edited caption instead of reverting it.
        manager.onResult(TdApi.UpdateChatIsMarkedAsUnread(chatId, true))
        manager.flushChatListNowForTesting()
        val afterSecondFlush = manager.chats.value.first { it.id == chatId }
        assertTrue(afterSecondFlush.isMarkedUnread)
        assertEquals("New edited caption", afterSecondFlush.lastMessage)
    }
}
