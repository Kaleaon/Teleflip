package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.resolveForTest
import com.teleflip.app.storage.ChatCacheStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ReversePollIndexAndEffectPatchTest {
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
            File.createTempFile("reverse-poll-effect-test", "").apply {
                delete()
                mkdirs()
            }
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun seedFifteenChats(
        effectChatId: Long? = null,
        effectMessageId: Long = 10L,
        effectId: Long = 9001L,
    ): Map<Long, List<MessageModel>> {
        val map = LinkedHashMap<Long, List<MessageModel>>()
        for (chatIndex in 1..LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS) {
            val chatId = chatIndex.toLong()
            val count =
                if (chatIndex == 1) {
                    LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT
                } else {
                    LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT
                }
            map[chatId] =
                (1L..count.toLong()).map { msgId ->
                    MessageModel(
                        id = msgId,
                        chatId = chatId,
                        senderName = "Sender $chatIndex",
                        text = "Message $msgId in chat $chatIndex",
                        time = "12:00",
                        isOutbound = false,
                        status = MessageStatus.READ,
                        mediaType = MediaType.NONE,
                        effectId = if (chatId == effectChatId && msgId == effectMessageId) effectId else 0L,
                    )
                }
        }
        return map
    }

    private fun createModelFlow(
        messagesFlow: MutableStateFlow<Map<Long, List<MessageModel>>>,
        client: Client = mockClient,
        pollMessageIds: BoundedCache<Pair<Long, Long>, Long> = BoundedCache(16),
        pollTargetsByPollId: MutableMap<Long, MutableSet<Pair<Long, Long>>> = HashMap(),
    ): MessageModelFlow =
        MessageModelFlow(
            messages = messagesFlow,
            chats = MutableStateFlow(emptyList<ChatModel>()),
            availableMessageEffectIds = MutableStateFlow(emptyList()),
            messageExtractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() }),
            extractMediaFileInfo = { Pair(0, null) },
            extractLinkPreview = { null },
            fileReferenceIndex = FileReferenceIndex(),
            downloadedFilePaths = BoundedCache(16),
            userCache = BoundedCache(16),
            messageEffectCache = BoundedCache(64),
            messageEffectPending = ConcurrentHashMap.newKeySet(),
            lastReadOutboxIds = BoundedCache(16),
            replacedMessageIds = BoundedCache(16),
            pollMessageIds = pollMessageIds,
            tdClient = { client },
            resultHandler = Client.ResultHandler {},
            getSenderDisplayName = { "Alice" },
            formatTime = { "12:00" },
            pollTargetsByPollId = pollTargetsByPollId,
        )

    private fun tdPoll(
        pollId: Long,
        question: String,
        voterCount: Int,
        isClosed: Boolean = false,
    ): TdApi.Poll =
        TdApi.Poll().apply {
            id = pollId
            this.question = TdApi.FormattedText(question, emptyArray())
            options =
                arrayOf(
                    TdApi.PollOption().apply {
                        text = TdApi.FormattedText("Yes", emptyArray())
                        this.voterCount = voterCount
                        votePercentage = 100
                        isChosen = voterCount > 0
                        id = "opt-yes"
                    },
                )
            totalVoterCount = voterCount
            isAnonymous = true
            this.isClosed = isClosed
            canSeeResults = true
            allowsRevoting = true
            canGetVoters = false
            closeDate = 0
        }

    private fun tdPollMessage(
        chatId: Long,
        messageId: Long,
        poll: TdApi.Poll,
    ): TdApi.Message =
        TdApi.Message().apply {
            id = messageId
            this.chatId = chatId
            date = 1_700_000_000
            content = TdApi.MessagePoll().apply { this.poll = poll }
        }

    private fun newManager(): TelegramManager =
        TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> ChatCacheStore(cacheDir) }).apply {
            setTdClientForTesting(mockClient)
        }

    @Suppress("UNCHECKED_CAST")
    private fun getPollTargets(manager: TelegramManager): MutableMap<Long, MutableSet<Pair<Long, Long>>> {
        val field = TelegramManager::class.java.getDeclaredField("pollTargetsByPollId")
        field.isAccessible = true
        return field.get(manager) as MutableMap<Long, MutableSet<Pair<Long, Long>>>
    }

    @Suppress("UNCHECKED_CAST")
    private fun getMessagesFlow(manager: TelegramManager): MutableStateFlow<Map<Long, List<MessageModel>>> {
        val field = TelegramManager::class.java.getDeclaredField("_messages")
        field.isAccessible = true
        return field.get(manager) as MutableStateFlow<Map<Long, List<MessageModel>>>
    }

    @Test
    fun resolveMessageEffectUpdatesOnlyMatchingChatAndPreservesOtherListReferences() {
        val targetChatId = 7L
        val targetMessageId = 12L
        val effectId = 9001L
        val initial = seedFifteenChats(effectChatId = targetChatId, effectMessageId = targetMessageId, effectId = effectId)
        val messagesFlow = MutableStateFlow(initial)
        val capturedHandler = AtomicReference<Client.ResultHandler>()

        doAnswer { invocation ->
            capturedHandler.set(invocation.getArgument(1))
            null
        }.`when`(mockClient).send(any(TdApi.GetMessageEffect::class.java), any(Client.ResultHandler::class.java))

        val modelFlow = createModelFlow(messagesFlow)
        val triggerMsg =
            TdApi.Message().apply {
                id = 999L
                chatId = targetChatId
                date = 1_700_000_000
                this.effectId = effectId
                content = TdApi.MessageText(TdApi.FormattedText("hi", emptyArray()), null, null)
            }
        modelFlow.toMessageModel(triggerMsg)

        val effect =
            TdApi.MessageEffect().apply {
                id = effectId
                emoji = "🔥"
                isPremium = true
            }
        capturedHandler.get().onResult(effect)

        val updated = messagesFlow.value
        assertNotSame(initial, updated)
        assertNotSame(initial[targetChatId], updated[targetChatId])
        val patched = updated[targetChatId]!!.first { it.id == targetMessageId }
        assertEquals("🔥", patched.effectEmoji)
        assertTrue(patched.effectIsPremium)

        for (chatId in 1L..LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS.toLong()) {
            if (chatId != targetChatId) {
                assertSame(
                    "Unchanged chat $chatId must preserve exact List reference",
                    initial[chatId],
                    updated[chatId],
                )
            }
        }
    }

    @Test
    fun resolveMessageEffectNoOpLeavesMessagesMapReferenceUnchanged() {
        val initial = seedFifteenChats(effectChatId = null)
        val messagesFlow = MutableStateFlow(initial)
        val capturedHandler = AtomicReference<Client.ResultHandler>()

        doAnswer { invocation ->
            capturedHandler.set(invocation.getArgument(1))
            null
        }.`when`(mockClient).send(any(TdApi.GetMessageEffect::class.java), any(Client.ResultHandler::class.java))

        val modelFlow = createModelFlow(messagesFlow)
        val triggerMsg =
            TdApi.Message().apply {
                id = 999L
                chatId = 99L
                date = 1_700_000_000
                effectId = 7777L
                content = TdApi.MessageText(TdApi.FormattedText("hi", emptyArray()), null, null)
            }
        modelFlow.toMessageModel(triggerMsg)

        capturedHandler.get().onResult(
            TdApi.MessageEffect().apply {
                id = 7777L
                emoji = "🎉"
                isPremium = false
            },
        )

        assertSame("No-op effect resolution must return identical messages map reference", initial, messagesFlow.value)
    }

    @Test
    fun resolveMessageEffectIsAtomicUnderConcurrentMessagesUpdates() {
        val initial =
            mapOf(
                1L to
                    listOf(
                        MessageModel(
                            id = 1L,
                            chatId = 1L,
                            senderName = "A",
                            text = "effect msg",
                            time = "12:00",
                            isOutbound = false,
                            effectId = 500L,
                        ),
                    ),
                2L to emptyList(),
            )
        val messagesFlow = MutableStateFlow(initial)
        val effectHandlers = ConcurrentHashMap<Long, Client.ResultHandler>()

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.GetMessageEffect>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            effectHandlers[query.effectId] = handler
            null
        }.`when`(mockClient).send(any(TdApi.GetMessageEffect::class.java), any(Client.ResultHandler::class.java))

        val modelFlow = createModelFlow(messagesFlow)
        val effectCount = 50
        seedPendingEffects(messagesFlow, modelFlow, effectCount)

        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(2)
        val concurrentWrites = 200

        val writerThread =
            Thread {
                startLatch.await()
                appendConcurrentChatMessages(messagesFlow, chatId = 2L, count = concurrentWrites)
                doneLatch.countDown()
            }

        val resolverThread =
            Thread {
                startLatch.await()
                for (i in 1..effectCount) {
                    val effectId = 1000L + i
                    effectHandlers[effectId]?.onResult(
                        TdApi.MessageEffect().apply {
                            id = effectId
                            emoji = "✨"
                            isPremium = i % 2 == 0
                        },
                    )
                }
                doneLatch.countDown()
            }

        writerThread.start()
        resolverThread.start()
        startLatch.countDown()
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS))

        assertEquals(concurrentWrites, messagesFlow.value[2L]?.size)
        val resolvedChat1 = messagesFlow.value[1L].orEmpty()
        for (i in 1..effectCount) {
            val msg = resolvedChat1.first { it.id == 100L + i }
            assertEquals("✨", msg.effectEmoji)
            assertEquals(i % 2 == 0, msg.effectIsPremium)
        }
    }

    private fun seedPendingEffects(
        messagesFlow: MutableStateFlow<Map<Long, List<MessageModel>>>,
        modelFlow: MessageModelFlow,
        effectCount: Int,
    ) {
        for (i in 1..effectCount) {
            val effectId = 1000L + i
            messagesFlow.update { current ->
                current + (
                    1L to (
                        current[1L].orEmpty() +
                            MessageModel(
                                id = 100L + i,
                                chatId = 1L,
                                senderName = "A",
                                text = "effect $i",
                                time = "12:00",
                                isOutbound = false,
                                effectId = effectId,
                            )
                    )
                )
            }
            modelFlow.toMessageModel(
                TdApi.Message().apply {
                    id = 100L + i
                    chatId = 1L
                    date = 1_700_000_000
                    this.effectId = effectId
                    content = TdApi.MessageText(TdApi.FormattedText("effect $i", emptyArray()), null, null)
                },
            )
        }
    }

    private fun appendConcurrentChatMessages(
        messagesFlow: MutableStateFlow<Map<Long, List<MessageModel>>>,
        chatId: Long,
        count: Int,
    ) {
        for (i in 1..count) {
            messagesFlow.update { current ->
                current + (
                    chatId to (
                        current[chatId].orEmpty() +
                            MessageModel(
                                id = i.toLong(),
                                chatId = chatId,
                                senderName = "B",
                                text = "concurrent $i",
                                time = "12:00",
                                isOutbound = false,
                            )
                    )
                )
            }
        }
    }

    @Test
    fun updatePollUpdatesOnlyIndexedChatPreservesOtherRefsAndPrunesStaleTargets() {
        val manager = newManager()
        val pollId = 42_000L
        val targetChatId = 5L
        val targetMsgId = 25L

        val initial = seedFifteenChats().toMutableMap()
        val initialPoll = tdPoll(pollId = pollId, question = "Initial?", voterCount = 1)
        manager.handleMessagesListForTesting(arrayOf(tdPollMessage(targetChatId, targetMsgId, initialPoll)))

        val indexedPollModel = manager.messages.value[targetChatId]!!.first { it.id == targetMsgId }
        val updatedChat5 = initial[targetChatId]!!.map { if (it.id == targetMsgId) indexedPollModel else it }
        initial[targetChatId] = updatedChat5
        val messagesFlow = getMessagesFlow(manager)
        messagesFlow.value = initial.toMap()
        val beforeMap = messagesFlow.value

        val updatedPoll = tdPoll(pollId = pollId, question = "Updated?", voterCount = 9, isClosed = true)
        manager.onResult(TdApi.UpdatePoll(updatedPoll))

        val afterMap = messagesFlow.value
        assertNotSame(beforeMap, afterMap)
        assertNotSame(beforeMap[targetChatId], afterMap[targetChatId])
        val patchedPoll = afterMap[targetChatId]!!.first { it.id == targetMsgId }
        assertEquals("Updated?", patchedPoll.pollQuestion)
        assertEquals(9, patchedPoll.pollTotalVoters)
        assertTrue(patchedPoll.pollIsClosed)
        assertEquals(1, patchedPoll.pollOptions.size)
        assertEquals(9, patchedPoll.pollOptions[0].voterCount)

        for (chatId in 1L..LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS.toLong()) {
            if (chatId != targetChatId) {
                assertSame("Unchanged chat $chatId must preserve exact List reference", beforeMap[chatId], afterMap[chatId])
            }
        }

        // Unknown poll leaves messages map reference untouched
        val beforeUnknown = messagesFlow.value
        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = 999_999L, question = "Unknown", voterCount = 3)))
        assertSame(beforeUnknown, messagesFlow.value)

        // Evict target chat -> UpdatePoll leaves messages unchanged and lazily prunes stale reverse index entry
        messagesFlow.value = messagesFlow.value - targetChatId
        val beforeEvictedChat = messagesFlow.value
        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = pollId, question = "After chat evict", voterCount = 10)))
        assertSame(beforeEvictedChat, messagesFlow.value)
        val pollTargets = getPollTargets(manager)
        synchronized(pollTargets) {
            assertFalse("Stale evicted-chat poll entry must be pruned", pollTargets.containsKey(pollId))
        }

        // Re-index poll, then remove only the poll message while keeping chat resident -> lazy prune
        val pollId2 = 42_001L
        manager.handleMessagesListForTesting(arrayOf(tdPollMessage(targetChatId, targetMsgId, tdPoll(pollId2, "Q2", 0))))
        messagesFlow.value = messagesFlow.value + (targetChatId to emptyList())
        val beforeMissingMsg = messagesFlow.value
        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = pollId2, question = "Q2 updated", voterCount = 2)))
        assertSame(beforeMissingMsg, messagesFlow.value)
        synchronized(pollTargets) {
            assertFalse("Stale missing-message poll entry must be pruned", pollTargets.containsKey(pollId2))
        }
    }

    @Test
    fun updatePollHandlesMultipleTargetsAndPrunesOnlyStaleOnes() {
        val manager = newManager()
        val sharedPollId = 88_000L
        val poll = tdPoll(pollId = sharedPollId, question = "Forwarded?", voterCount = 1)
        manager.handleMessagesListForTesting(arrayOf(tdPollMessage(1L, 10L, poll)))
        manager.handleMessagesListForTesting(arrayOf(tdPollMessage(2L, 20L, poll)))
        manager.handleMessagesListForTesting(arrayOf(tdPollMessage(3L, 30L, poll)))

        val messagesFlow = getMessagesFlow(manager)
        // Evict chat 3 while keeping chats 1 and 2 resident, plus an unrelated chat 4
        val chat4List =
            listOf(
                MessageModel(
                    id = 40L,
                    chatId = 4L,
                    senderName = "Bob",
                    text = "unrelated",
                    time = "12:00",
                    isOutbound = false,
                ),
            )
        messagesFlow.value = (messagesFlow.value - 3L) + (4L to chat4List)

        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = sharedPollId, question = "Forwarded updated", voterCount = 5)))

        assertEquals(5, messagesFlow.value[1L]!!.first { it.id == 10L }.pollTotalVoters)
        assertEquals(5, messagesFlow.value[2L]!!.first { it.id == 20L }.pollTotalVoters)
        assertSame(chat4List, messagesFlow.value[4L])

        val pollTargets = getPollTargets(manager)
        synchronized(pollTargets) {
            assertEquals(setOf(1L to 10L, 2L to 20L), pollTargets[sharedPollId])
        }
    }

    @Test
    fun pollMessageIdsEvictionPastLimitRemovesReverseIndexEntriesAndDropsEmptySets() {
        val manager = newManager()
        val total = TelegramManager.POLL_MESSAGE_CACHE_LIMIT + 15
        for (i in 1L..total.toLong()) {
            val poll = tdPoll(pollId = 100_000L + i, question = "Poll $i", voterCount = 0)
            manager.handleMessagesListForTesting(arrayOf(tdPollMessage(chatId = 1L, messageId = i, poll = poll)))
        }

        val pollTargets = getPollTargets(manager)
        synchronized(pollTargets) {
            assertEquals(TelegramManager.POLL_MESSAGE_CACHE_LIMIT, pollTargets.size)
            for (evicted in 1L..15L) {
                assertFalse("Evicted poll $evicted must be removed from reverse index", pollTargets.containsKey(100_000L + evicted))
            }
            for (retained in 16L..total.toLong()) {
                assertTrue("Retained poll $retained must remain in reverse index", pollTargets.containsKey(100_000L + retained))
            }
        }
    }
}
