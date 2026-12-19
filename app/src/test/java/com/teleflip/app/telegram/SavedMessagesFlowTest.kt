// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.SavedMessagesTopicKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class SavedMessagesFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        testScope = CoroutineScope(SupervisorJob() + testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun fakeMessage(
        id: Long,
        text: String,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            chatId = 999L
            date = 1_700_000_000
            content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
        }

    private fun toModel(msg: TdApi.Message): MessageModel {
        val text = (msg.content as? TdApi.MessageText)?.text?.text.orEmpty()
        return MessageModel(
            id = msg.id,
            chatId = msg.chatId,
            senderName = "Me",
            text = text,
            time = "12:00",
            isOutbound = true,
        )
    }

    private fun createFlow(
        chatMap: MutableMap<Long, ChatModel> = ConcurrentHashMap(),
        handler: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() },
    ): SavedMessagesFlow =
        SavedMessagesFlow(
            scope = testScope,
            hasClient = { true },
            sendQuery = { fn -> handler(fn) },
            chatMap = chatMap,
            toMessageModel = { toModel(it) },
            extractMessageText = { (it.content as? TdApi.MessageText)?.text?.text.orEmpty() },
            formatTime = { "12:00" },
            reportOperationError = {},
        )

    @Test
    fun topicUpdatesSortResolveTitlesAndRemoveZeroOrder() {
        val chatMap = ConcurrentHashMap<Long, ChatModel>()
        chatMap[42L] =
            ChatModel(
                id = 42L,
                title = "Alice",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "A",
            )
        val flow = createFlow(chatMap = chatMap)

        val myNotes =
            TdApi.SavedMessagesTopic().apply {
                id = 1L
                type = TdApi.SavedMessagesTopicTypeMyNotes()
                isPinned = true
                order = 100L
                lastMessage = fakeMessage(10L, "Note body")
            }
        val fromAlice =
            TdApi.SavedMessagesTopic().apply {
                id = 2L
                type = TdApi.SavedMessagesTopicTypeSavedFromChat(42L)
                isPinned = false
                order = 300L
                lastMessage = fakeMessage(11L, "From Alice")
            }

        flow.applyTopicUpdate(TdApi.UpdateSavedMessagesTopic(myNotes))
        flow.applyTopicUpdate(TdApi.UpdateSavedMessagesTopic(fromAlice))
        flow.flushTopicsNowForTesting()
        flow.applyTopicCountUpdate(TdApi.UpdateSavedMessagesTopicCount(2))

        assertEquals(2, flow.topicCount.value)
        assertEquals(listOf(2L, 1L), flow.topics.value.map { it.topicId })
        assertEquals("Alice", flow.topics.value[0].title)
        assertEquals(SavedMessagesTopicKind.MY_NOTES, flow.topics.value[1].kind)
        assertEquals("My Notes", flow.topics.value[1].title)

        // Removing a topic sets order = 0
        fromAlice.order = 0L
        flow.applyTopicUpdate(TdApi.UpdateSavedMessagesTopic(fromAlice))
        flow.flushTopicsNowForTesting()
        assertEquals(listOf(1L), flow.topics.value.map { it.topicId })
    }

    @Test
    fun loadTopicHistoryIsolatesScopedMessagesAndAppendsOlderPages() {
        val sentQueries = mutableListOf<TdApi.GetSavedMessagesTopicHistory>()
        val flow =
            createFlow { fn ->
                when (fn) {
                    is TdApi.GetSavedMessagesTopicHistory -> {
                        sentQueries.add(fn)
                        if (fn.fromMessageId == 0L) {
                            TdApi.Messages(2, arrayOf(fakeMessage(200L, "Newer"), fakeMessage(150L, "Middle")))
                        } else {
                            TdApi.Messages(1, arrayOf(fakeMessage(100L, "Older")))
                        }
                    }
                    else -> TdApi.Ok()
                }
            }

        flow.setActiveFilter(SavedMessagesFilter(topicId = 7L, topicTitle = "My Notes"))
        flow.loadTopicHistory(topicId = 7L)
        assertEquals(listOf(150L, 200L), flow.scopedMessages.value.map { it.id })

        flow.loadOlderScopedMessages(oldestMessageId = 150L)
        assertEquals(listOf(100L, 150L, 200L), flow.scopedMessages.value.map { it.id })
        assertEquals(2, sentQueries.size)
        assertEquals(150L, sentQueries[1].fromMessageId)
    }

    @Test
    fun tagsLoadRenameAndSearchSavedMessagesWorkAndHandlePremiumGracefully() {
        var lastSetLabel: TdApi.SetSavedMessagesTagLabel? = null
        var lastSearch: TdApi.SearchSavedMessages? = null
        val flow =
            createFlow { fn ->
                when (fn) {
                    is TdApi.GetSavedMessagesTags ->
                        TdApi.SavedMessagesTags(
                            arrayOf(
                                TdApi.SavedMessagesTag(TdApi.ReactionTypeEmoji("⭐"), "Work", 5),
                            ),
                        )
                    is TdApi.SetSavedMessagesTagLabel -> {
                        lastSetLabel = fn
                        TdApi.Ok()
                    }
                    is TdApi.SearchSavedMessages -> {
                        lastSearch = fn
                        TdApi.FoundChatMessages(1, arrayOf(fakeMessage(501L, "Tagged note")), 0L)
                    }
                    else -> TdApi.Ok()
                }
            }

        var loadedCount = 0
        flow.loadTags(0L) { tags, error ->
            assertNull(error)
            loadedCount = tags.size
        }
        assertEquals(1, loadedCount)
        assertEquals("Work", flow.tagsByTopic.value[0L]?.first()?.label)

        var renamed = false
        flow.setTagLabel("⭐", "Priority") { ok, error ->
            assertNull(error)
            renamed = ok
        }
        assertTrue(renamed)
        assertEquals("Priority", lastSetLabel?.label)

        flow.setActiveFilter(SavedMessagesFilter(tagKey = "⭐", tagEmoji = "⭐", tagLabel = "Priority", query = "note"))
        flow.searchSavedMessages(topicId = 0L, tagKey = "⭐", query = "note")
        assertNotNull(lastSearch)
        assertEquals("note", lastSearch?.query)
        assertEquals(listOf(501L), flow.scopedMessages.value.map { it.id })

        // Verify live reaction and delete mirroring on scoped messages
        flow.updateScopedMessageReactions(
            501L,
            listOf(MessageReactionSummary(key = "⭐", totalCount = 1, isChosen = true)),
        )
        assertEquals(1, flow.findScopedMessage(501L)?.reactions?.size)
        flow.removeDeletedScopedMessages(setOf(501L))
        assertTrue(flow.scopedMessages.value.isEmpty())
    }

    @Test
    fun premiumErrorReturnsFriendlyNotice() {
        val flow =
            createFlow { fn ->
                when (fn) {
                    is TdApi.GetSavedMessagesTags -> TdApi.Error(400, "PREMIUM_ACCOUNT_REQUIRED")
                    else -> TdApi.Ok()
                }
            }
        var receivedError: String? = null
        flow.loadTags(0L) { _, err -> receivedError = err }
        assertEquals(SavedMessagesPolicy.premiumRequiredMessage(), receivedError)
        assertFalse(receivedError.isNullOrBlank())
    }

    @Test
    fun loadTopicHistoryCapsActiveAt250AndPreservesOlderPagesOnUpwardScroll() {
        val flow =
            createFlow { fn ->
                when (fn) {
                    is TdApi.GetSavedMessagesTopicHistory -> {
                        val range = if (fn.fromMessageId == 0L) (201L..400L) else (101L..200L)
                        val msgs = range.reversed().map { fakeMessage(it, "msg $it") }.toTypedArray()
                        TdApi.Messages(msgs.size, msgs)
                    }
                    else -> TdApi.Ok()
                }
            }

        flow.setActiveFilter(SavedMessagesFilter(topicId = 7L, topicTitle = "Topic 7"))
        flow.loadTopicHistory(topicId = 7L, fromMessageId = 0L)
        assertEquals(200, flow.scopedMessages.value.size)

        flow.loadTopicHistory(topicId = 7L, fromMessageId = 201L)
        assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, flow.scopedMessages.value.size)
        assertEquals(101L, flow.scopedMessages.value.first().id)
        assertEquals(350L, flow.scopedMessages.value.last().id)
    }

    @Test
    fun searchSavedMessagesCapsActiveAt250AndPreservesOlderPagesOnUpwardScroll() {
        val flow =
            createFlow { fn ->
                when (fn) {
                    is TdApi.SearchSavedMessages -> {
                        val range = if (fn.fromMessageId == 0L) (201L..400L) else (101L..200L)
                        val msgs = range.reversed().map { fakeMessage(it, "hit $it") }.toTypedArray()
                        TdApi.FoundChatMessages(msgs.size, msgs, 101L)
                    }
                    else -> TdApi.Ok()
                }
            }

        flow.setActiveFilter(SavedMessagesFilter(tagKey = "⭐", tagEmoji = "⭐", query = "hit"))
        flow.searchSavedMessages(topicId = 0L, tagKey = "⭐", query = "hit", fromMessageId = 0L)
        assertEquals(200, flow.scopedMessages.value.size)

        flow.searchSavedMessages(topicId = 0L, tagKey = "⭐", query = "hit", fromMessageId = 201L)
        assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, flow.scopedMessages.value.size)
        assertEquals(101L, flow.scopedMessages.value.first().id)
        assertEquals(350L, flow.scopedMessages.value.last().id)
    }

    @Test
    fun switchingTopicTrimsPreviousTo50AndEvictsLruPast15Topics() {
        val flow =
            createFlow { fn ->
                when (fn) {
                    is TdApi.GetSavedMessagesTopicHistory -> {
                        val base = fn.savedMessagesTopicId * 1000L
                        val count = if (fn.savedMessagesTopicId == 1L) 120 else 10
                        val msgs = (1..count).reversed().map { fakeMessage(base + it, "m$it") }.toTypedArray()
                        TdApi.Messages(msgs.size, msgs)
                    }
                    else -> TdApi.Ok()
                }
            }

        flow.setActiveFilter(SavedMessagesFilter(topicId = 1L, topicTitle = "Topic 1"))
        flow.loadTopicHistory(topicId = 1L)
        assertEquals(120, flow.cachedTopicHistoryForTesting(1L)?.size)

        // Switching away trims topic 1 to 50 newest messages
        flow.setActiveFilter(SavedMessagesFilter(topicId = 2L, topicTitle = "Topic 2"))
        val trimmed = flow.cachedTopicHistoryForTesting(1L)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, trimmed?.size)
        assertEquals(1071L, trimmed?.first()?.id)
        assertEquals(1120L, trimmed?.last()?.id)

        // Caching 15 more topics (2..16) evicts least-recently-used topic 1
        for (topicId in 2L..16L) {
            flow.loadTopicHistory(topicId = topicId)
        }
        assertEquals(LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS, flow.cachedTopicIdsForTesting())
        assertNull(flow.cachedTopicHistoryForTesting(1L))
        assertNotNull(flow.cachedTopicHistoryForTesting(16L))
    }

    @Test
    fun tagsByTopicCapsAt16AndPinsGlobalAndActiveTopic() {
        val flow = createFlow()
        flow.setActiveFilter(SavedMessagesFilter(topicId = 5L, topicTitle = "Active"))

        val sampleTags = TdApi.SavedMessagesTags(arrayOf(TdApi.SavedMessagesTag(TdApi.ReactionTypeEmoji("⭐"), "Work", 1)))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(SavedMessagesPolicy.ALL_SAVED_TOPIC_ID, sampleTags))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(5L, sampleTags))
        for (topicId in 10L..29L) {
            flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(topicId, sampleTags))
        }

        val map = flow.tagsByTopic.value
        assertEquals(16, map.size)
        assertTrue(map.containsKey(SavedMessagesPolicy.ALL_SAVED_TOPIC_ID))
        assertTrue(map.containsKey(5L))
        assertFalse(map.containsKey(10L))
        assertTrue(map.containsKey(29L))
    }

    @Test
    fun onTrimMemoryEvictsInactiveAtTier1AndTrimsActiveAtTier2() {
        val flow =
            createFlow { fn ->
                when (fn) {
                    is TdApi.GetSavedMessagesTopicHistory -> {
                        val count = if (fn.savedMessagesTopicId == 1L) 120 else 30
                        val msgs = (1..count).reversed().map { fakeMessage(fn.savedMessagesTopicId * 1000L + it, "m$it") }.toTypedArray()
                        TdApi.Messages(msgs.size, msgs)
                    }
                    is TdApi.GetChat -> TdApi.Chat().apply { title = "Resolved Chat" }
                    else -> TdApi.Ok()
                }
            }

        flow.setActiveFilter(SavedMessagesFilter(topicId = 1L, topicTitle = "Topic 1"))
        flow.loadTopicHistory(topicId = 1L)
        flow.loadTopicHistory(topicId = 2L)

        val tdTags = TdApi.SavedMessagesTags(arrayOf(TdApi.SavedMessagesTag(TdApi.ReactionTypeEmoji("⭐"), "Tag", 2)))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(0L, tdTags))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(1L, tdTags))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(2L, tdTags))

        val topicWithSource =
            TdApi.SavedMessagesTopic().apply {
                id = 50L
                type = TdApi.SavedMessagesTopicTypeSavedFromChat(500L)
                order = 100L
            }
        flow.applyTopicUpdate(TdApi.UpdateSavedMessagesTopic(topicWithSource))
        assertEquals(1, flow.resolvedSourceChatTitlesCountForTesting())

        // Below Tier 1: no eviction
        flow.onTrimMemory(MemoryTrimPolicy.TRIM_HEAVY_CACHE_LEVEL - 1)
        assertEquals(2, flow.cachedTopicIdsForTesting())
        assertEquals(3, flow.tagsByTopic.value.size)

        // Tier 1 (TRIM_MEMORY_RUNNING_LOW): evict inactive topics, non-global/non-active tags, and source titles
        flow.onTrimMemory(MemoryTrimPolicy.TRIM_HEAVY_CACHE_LEVEL)
        assertEquals(1, flow.cachedTopicIdsForTesting())
        assertNull(flow.cachedTopicHistoryForTesting(2L))
        assertEquals(120, flow.cachedTopicHistoryForTesting(1L)?.size)
        assertEquals(120, flow.scopedMessages.value.size)
        assertEquals(setOf(0L, 1L), flow.tagsByTopic.value.keys)
        assertEquals(0, flow.resolvedSourceChatTitlesCountForTesting())

        // Tier 2 (TRIM_MEMORY_RUNNING_CRITICAL): also trim active topic and scopedMessages to 50
        flow.onTrimMemory(MemoryTrimPolicy.TRIM_LOOKUP_CACHE_LEVEL)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, flow.cachedTopicHistoryForTesting(1L)?.size)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, flow.scopedMessages.value.size)
    }

    @Test
    fun hundredTopicUpdatesDeduplicateGetChatCapConcurrencyAt4AndCoalesceSorts(): Unit =
        runBlocking {
            val asyncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val activeGetChats = AtomicInteger(0)
                val maxConcurrentGetChats = AtomicInteger(0)
                val requestedChatIds = CopyOnWriteArrayList<Long>()
                val flow =
                    SavedMessagesFlow(
                        scope = asyncScope,
                        hasClient = { true },
                        sendQuery = { fn ->
                            when (fn) {
                                is TdApi.GetChat -> {
                                    requestedChatIds.add(fn.chatId)
                                    val concurrent = activeGetChats.incrementAndGet()
                                    maxConcurrentGetChats.accumulateAndGet(concurrent, ::maxOf)
                                    try {
                                        delay(15L)
                                        TdApi.Chat().apply {
                                            id = fn.chatId
                                            title = "Chat ${fn.chatId}"
                                        }
                                    } finally {
                                        activeGetChats.decrementAndGet()
                                    }
                                }
                                else -> TdApi.Ok()
                            }
                        },
                        chatMap = ConcurrentHashMap(),
                        toMessageModel = { toModel(it) },
                        extractMessageText = { "" },
                        formatTime = { "12:00" },
                        reportOperationError = {},
                        topicFlushDelayMs = 60L,
                    )

                // 100 topic updates sharing 50 unique sourceChatIds (2 topics per sourceChatId)
                for (idx in 1..100) {
                    val sourceId = ((idx - 1) % 50 + 1).toLong()
                    val topic =
                        TdApi.SavedMessagesTopic().apply {
                            id = idx.toLong()
                            type = TdApi.SavedMessagesTopicTypeSavedFromChat(sourceId)
                            order = idx.toLong() * 10L
                        }
                    flow.applyTopicUpdate(TdApi.UpdateSavedMessagesTopic(topic))
                }

                // Wait until all 100 topics have resolved titles
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline) {
                    val current = flow.topics.value
                    if (current.size == 100 && current.none { it.title.startsWith("Chat #") }) {
                        break
                    }
                    delay(20L)
                }

                assertEquals(100, flow.topics.value.size)
                assertTrue(flow.topics.value.none { it.title.startsWith("Chat #") })
                assertEquals(50, requestedChatIds.size)
                assertEquals(50, requestedChatIds.toSet().size)
                assertTrue("Expected <= 4 concurrent GetChat calls, saw ${maxConcurrentGetChats.get()}", maxConcurrentGetChats.get() <= 4)
                assertTrue("Expected coalesced sorts (< 20), saw ${flow.sortTopicsInvocations.get()}", flow.sortTopicsInvocations.get() < 20)
            } finally {
                asyncScope.cancel()
            }
        }
}
