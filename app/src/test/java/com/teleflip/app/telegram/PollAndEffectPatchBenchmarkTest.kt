package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollCountryCodesLabel
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.PollVoteRestrictionLabel
import com.teleflip.app.model.resolveForTest
import com.teleflip.app.storage.ChatCacheStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.util.concurrent.atomic.AtomicReference

/**
 * Before-and-after JVM benchmark over 15 resident chats (950 messages:
 * 250 in active chat + 14 x 50 in inactive chats) measuring:
 * - 1,000 TdApi.UpdatePoll dispatches (linear scan vs O(1) reverse poll index)
 * - 100 resolveMessageEffect callbacks (full mapValues copy vs copy-on-write messages.update)
 */
class PollAndEffectPatchBenchmarkTest {
    private data class PollBenchResult(
        val elapsedMs: Double,
        val lookups: Long,
        val listCopies: Long,
    )

    private data class EffectBenchResult(
        val elapsedMs: Double,
        val listCopies: Long,
        val finalEmoji: String,
    )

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
            File.createTempFile("poll-effect-bench", "").apply {
                delete()
                mkdirs()
            }
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun build950MessageCache(
        pollChatId: Long,
        pollMsgId: Long,
        effectChatId: Long,
        effectMsgId: Long,
        effectId: Long,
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
                        text = if (chatId == pollChatId && msgId == pollMsgId) "Poll" else "Msg $msgId",
                        time = "12:00",
                        isOutbound = false,
                        status = MessageStatus.READ,
                        mediaType = if (chatId == pollChatId && msgId == pollMsgId) MediaType.POLL else MediaType.NONE,
                        effectId = if (chatId == effectChatId && msgId == effectMsgId) effectId else 0L,
                    )
                }
        }
        return map
    }

    private fun tdPoll(
        pollId: Long,
        voterCount: Int,
    ): TdApi.Poll =
        TdApi.Poll().apply {
            id = pollId
            question = TdApi.FormattedText("Benchmark poll?", emptyArray())
            options =
                arrayOf(
                    TdApi.PollOption().apply {
                        text = TdApi.FormattedText("Option A", emptyArray())
                        this.voterCount = voterCount
                        votePercentage = 100
                        isChosen = true
                        id = "a"
                    },
                )
            totalVoterCount = voterCount
            isAnonymous = true
            isClosed = false
            canSeeResults = true
            allowsRevoting = true
            canGetVoters = false
            closeDate = 0
        }

    private fun countChangedLists(
        prev: Map<Long, List<MessageModel>>,
        next: Map<Long, List<MessageModel>>,
    ): Long {
        var changed = 0L
        for ((chatId, list) in next) {
            if (list !== prev[chatId]) changed++
        }
        return changed
    }

    private fun measureLegacyUpdatePoll(
        baseCache: Map<Long, List<MessageModel>>,
        pollChatId: Long,
        pollMsgId: Long,
        pollId: Long,
        iterations: Int,
    ): PollBenchResult {
        val legacyPollCache = BoundedCache<Pair<Long, Long>, Long>(TelegramManager.POLL_MESSAGE_CACHE_LIMIT)
        legacyPollCache[pollChatId to pollMsgId] = pollId
        val flow = MutableStateFlow(baseCache)
        var lookups = 0L
        var listCopies = 0L

        val startNs = System.nanoTime()
        for (i in 1..iterations) {
            val poll = tdPoll(pollId, i)
            val prev = flow.value
            flow.update { current ->
                var updatedMap: MutableMap<Long, List<MessageModel>>? = null
                var options: List<PollOption>? = null
                for ((chatId, chatMessages) in current) {
                    val hasMatch =
                        chatMessages.any {
                            lookups++
                            legacyPollCache[chatId to it.id] == poll.id
                        }
                    if (!hasMatch) continue
                    val resolvedOptions =
                        options ?: poll.options.mapIndexed { idx, opt ->
                            PollOption(opt.text.text, opt.voterCount, opt.votePercentage, opt.isChosen, opt.id, originalIndex = idx)
                        }.also { options = it }
                    val targetMap = updatedMap ?: current.toMutableMap().also { updatedMap = it }
                    targetMap[chatId] =
                        chatMessages.map { message ->
                            lookups++
                            if (legacyPollCache[chatId to message.id] == poll.id) {
                                copyPollFields(message, poll, resolvedOptions)
                            } else {
                                message
                            }
                        }
                }
                updatedMap ?: current
            }
            listCopies += countChangedLists(prev, flow.value)
        }
        return PollBenchResult((System.nanoTime() - startNs) / 1_000_000.0, lookups, listCopies)
    }

    private fun copyPollFields(
        message: MessageModel,
        poll: TdApi.Poll,
        options: List<PollOption>,
    ): MessageModel =
        message.withSecondaryMetadata { meta ->
            meta.copy(
                pollQuestion = poll.question.text,
                pollOptions = options,
                pollIsAnonymous = poll.isAnonymous,
                pollIsClosed = poll.isClosed,
                pollTotalVoters = poll.totalVoterCount,
                pollMembersOnly = poll.membersOnly,
                pollVoteRestriction = PollVoteRestrictionLabel.encode(poll.voteRestrictionReason),
                pollCountryCodes = PollCountryCodesLabel.encode(poll.countryCodes),
                pollAllowsRevoting = poll.allowsRevoting,
                pollCanGetVoters = poll.canGetVoters,
                pollResultsHidden = !poll.canSeeResults,
                pollCloseDate = poll.closeDate,
            )
        }

    @Suppress("UNCHECKED_CAST")
    private fun measureIndexedUpdatePoll(
        baseCache: Map<Long, List<MessageModel>>,
        pollChatId: Long,
        pollMsgId: Long,
        pollId: Long,
        iterations: Int,
    ): PollBenchResult {
        val manager =
            TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> ChatCacheStore(cacheDir) }).apply {
                setTdClientForTesting(mockClient)
            }
        manager.handleMessagesListForTesting(
            arrayOf(
                TdApi.Message().apply {
                    id = pollMsgId
                    chatId = pollChatId
                    date = 1_700_000_000
                    content = TdApi.MessagePoll().apply { poll = tdPoll(pollId, 0) }
                },
            ),
        )
        val managerMessagesField = TelegramManager::class.java.getDeclaredField("_messages").apply { isAccessible = true }
        val flow = managerMessagesField.get(manager) as MutableStateFlow<Map<Long, List<MessageModel>>>
        flow.value = baseCache

        var listCopies = 0L
        val startNs = System.nanoTime()
        for (i in 1..iterations) {
            val prev = flow.value
            manager.onResult(TdApi.UpdatePoll(tdPoll(pollId, i)))
            listCopies += countChangedLists(prev, flow.value)
        }
        assertEquals(iterations, flow.value[pollChatId]!!.first { it.id == pollMsgId }.pollTotalVoters)
        return PollBenchResult((System.nanoTime() - startNs) / 1_000_000.0, 0L, listCopies)
    }

    private fun measureLegacyEffectPatch(
        baseCache: Map<Long, List<MessageModel>>,
        effectChatId: Long,
        effectMsgId: Long,
        effectId: Long,
        iterations: Int,
    ): EffectBenchResult {
        val flow = MutableStateFlow(baseCache)
        for (i in 1..20) {
            applyLegacyEffect(flow, effectId, "w$i")
        }
        flow.value = baseCache
        var listCopies = 0L
        val startNs = System.nanoTime()
        for (i in 1..iterations) {
            val prev = flow.value
            applyLegacyEffect(flow, effectId, "🔥$i")
            listCopies += countChangedLists(prev, flow.value)
        }
        val finalEmoji = flow.value[effectChatId]!!.first { it.id == effectMsgId }.effectEmoji
        return EffectBenchResult((System.nanoTime() - startNs) / 1_000_000.0, listCopies, finalEmoji)
    }

    private fun applyLegacyEffect(
        flow: MutableStateFlow<Map<Long, List<MessageModel>>>,
        effectId: Long,
        emoji: String,
    ) {
        flow.value =
            flow.value.mapValues { (_, list) ->
                list.map { message ->
                    if (message.effectId == effectId && message.effectEmoji != emoji) {
                        message.copy(effectEmoji = emoji, effectIsPremium = true)
                    } else {
                        message
                    }
                }
            }
    }

    private fun measureCowEffectPatch(
        baseCache: Map<Long, List<MessageModel>>,
        effectChatId: Long,
        effectMsgId: Long,
        effectId: Long,
        iterations: Int,
    ): EffectBenchResult {
        val flow = MutableStateFlow(baseCache)
        val capturedHandler = AtomicReference<Client.ResultHandler>()
        doAnswer { invocation ->
            capturedHandler.set(invocation.getArgument(1))
            null
        }.`when`(mockClient).send(any(TdApi.GetMessageEffect::class.java), any(Client.ResultHandler::class.java))
        val modelFlow =
            MessageModelFlow(
                messages = flow,
                findChatById = { null },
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
                pollMessageIds = BoundedCache(16),
                tdClient = { mockClient },
                resultHandler = Client.ResultHandler {},
                getSenderDisplayName = { "Alice" },
                formatTime = { "12:00" },
            )
        modelFlow.toMessageModel(
            TdApi.Message().apply {
                id = 9999L
                chatId = effectChatId
                date = 1_700_000_000
                this.effectId = effectId
                content = TdApi.MessageText(TdApi.FormattedText("trigger", emptyArray()), null, null)
            },
        )
        val handler = capturedHandler.get()
        for (i in 1..20) {
            handler.onResult(
                TdApi.MessageEffect().apply {
                    id = effectId
                    emoji = "w$i"
                    isPremium = true
                },
            )
        }
        flow.value = baseCache
        var listCopies = 0L
        val startNs = System.nanoTime()
        for (i in 1..iterations) {
            val prev = flow.value
            handler.onResult(
                TdApi.MessageEffect().apply {
                    id = effectId
                    emoji = "🔥$i"
                    isPremium = true
                },
            )
            listCopies += countChangedLists(prev, flow.value)
        }
        val finalEmoji = flow.value[effectChatId]!!.first { it.id == effectMsgId }.effectEmoji
        return EffectBenchResult((System.nanoTime() - startNs) / 1_000_000.0, listCopies, finalEmoji)
    }

    @Test
    fun benchmarkUpdatePollAndResolveMessageEffectOver950Messages() {
        val pollChatId = 15L
        val pollMsgId = 50L
        val pollId = 700_001L
        val effectChatId = 14L
        val effectMsgId = 25L
        val effectId = 800_001L
        val pollIterations = 1_000
        val effectIterations = 100

        val baseCache = build950MessageCache(pollChatId, pollMsgId, effectChatId, effectMsgId, effectId)
        assertEquals(15, baseCache.size)
        assertEquals(950, baseCache.values.sumOf { it.size })

        val beforePoll = measureLegacyUpdatePoll(baseCache, pollChatId, pollMsgId, pollId, pollIterations)
        val afterPoll = measureIndexedUpdatePoll(baseCache, pollChatId, pollMsgId, pollId, pollIterations)
        val beforeEffect = measureLegacyEffectPatch(baseCache, effectChatId, effectMsgId, effectId, effectIterations)
        val afterEffect = measureCowEffectPatch(baseCache, effectChatId, effectMsgId, effectId, effectIterations)

        println(
            "PollAndEffectPatchBenchmark (15 chats / 950 msgs): " +
                "UpdatePoll x$pollIterations BEFORE=${"%.2f".format(beforePoll.elapsedMs)}ms " +
                "(lookups=${beforePoll.lookups}, pairAllocs=${beforePoll.lookups}) | " +
                "AFTER=${"%.2f".format(afterPoll.elapsedMs)}ms (listCopies=${afterPoll.listCopies}, nonPollPairAllocs=0) || " +
                "resolveMessageEffect x$effectIterations BEFORE=${"%.2f".format(beforeEffect.elapsedMs)}ms " +
                "(listCopies=${beforeEffect.listCopies}) | " +
                "AFTER=${"%.2f".format(afterEffect.elapsedMs)}ms (listCopies=${afterEffect.listCopies})",
        )

        assertEquals(pollIterations.toLong(), afterPoll.listCopies)
        assertEquals((effectIterations * 15).toLong(), beforeEffect.listCopies)
        assertEquals(effectIterations.toLong(), afterEffect.listCopies)
        assertTrue(
            "Expected BEFORE UpdatePoll lookups (${beforePoll.lookups}) to reflect full-cache scan",
            beforePoll.lookups >= pollIterations * 950L,
        )
        assertEquals("🔥$effectIterations", afterEffect.finalEmoji)
    }
}
