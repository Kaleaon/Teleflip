package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class)
class ChatMapLookupFlowsTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val extractFlow = MessageExtractFlow()

    @Before
    fun setUp() {
        setTestMainDispatcher(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleChat(
        id: Long,
        title: String,
        chatType: ChatType = ChatType.GROUP,
        pinnedIds: List<Long> = emptyList(),
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "10:00",
            unreadCount = 0,
            chatType = chatType,
            avatarLetters = title.take(2).uppercase(),
            pinnedMessageIds = pinnedIds,
        )

    private fun buildModelFlow(
        messages: MutableStateFlow<Map<Long, List<MessageModel>>> = MutableStateFlow(emptyMap()),
        findChatById: (Long) -> ChatModel?,
    ): MessageModelFlow =
        MessageModelFlow(
            messages = messages,
            findChatById = findChatById,
            availableMessageEffectIds = MutableStateFlow(emptyList()),
            messageExtractFlow = extractFlow,
            extractMediaFileInfo = { Pair(0, null) },
            extractLinkPreview = { null },
            fileReferenceIndex = FileReferenceIndex(),
            downloadedFilePaths = BoundedCache(16),
            userCache = BoundedCache(16),
            messageEffectCache = BoundedCache(16),
            messageEffectPending = mutableSetOf(),
            lastReadOutboxIds = BoundedCache(16),
            replacedMessageIds = BoundedCache(16),
            pollMessageIds = BoundedCache(16),
            tdClient = { null },
            resultHandler = Client.ResultHandler { },
            getSenderDisplayName = { "Alex" },
            formatTime = { "10:00" },
        )

    private fun buildListFlow(
        messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
        findChatById: (Long) -> ChatModel?,
        mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean = { _, _ -> false },
        toMessageModel: (TdApi.Message) -> MessageModel,
    ): MessageListFlow =
        MessageListFlow(
            messages = messages,
            findChatById = findChatById,
            mutateChat = mutateChat,
            replacedMessageIds = BoundedCache(16),
            downloadedFilePaths = BoundedCache(16),
            openChatId = { 0L },
            toMessageModel = toMessageModel,
            applyLiveMessageRetention = { current, chatId, updated, _ -> current + (chatId to updated) },
            resolveReplyPreviewAsync = { _, _ -> },
        )

    private fun buildSecretFlow(
        findChatById: (Long) -> ChatModel?,
        sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() },
        reportOperationError: (String) -> Unit = {},
    ): SecretChatFlow =
        SecretChatFlow(
            scope = CoroutineScope(testDispatcher),
            tdClient = { mock(Client::class.java) },
            findChatById = findChatById,
            mutateChat = { _, _ -> false },
            sendQuery = sendQuery,
            cacheCreatedChat = { error("Unused") },
            reportOperationError = reportOperationError,
        )

    private fun sampleMessage(
        id: Long,
        chatId: Long,
        forwardOrigin: TdApi.MessageOrigin? = null,
        paidReactorChatId: Long? = null,
        isPinned: Boolean = false,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            this.isPinned = isPinned
            this.content = TdApi.MessageText(TdApi.FormattedText("msg-$id", emptyArray()), null, null)
            if (forwardOrigin != null) {
                this.forwardInfo = TdApi.MessageForwardInfo().apply { origin = forwardOrigin }
            }
            if (paidReactorChatId != null) {
                val reactor = TdApi.PaidReactor(TdApi.MessageSenderChat(paidReactorChatId), 25L, true, false, false)
                this.interactionInfo =
                    TdApi.MessageInteractionInfo(
                        1,
                        0,
                        null,
                        TdApi.MessageReactions(emptyArray(), false, arrayOf(reactor), false),
                    )
            }
        }

    @Test
    fun messageModelFlowResolvesForwardAndPaidReactorTitlesInSingleLookupEach() {
        val chatMap =
            mapOf(
                10L to sampleChat(10L, "Design Group"),
                20L to sampleChat(20L, "Release Notes", ChatType.CHANNEL),
                30L to sampleChat(30L, "Supporter Channel", ChatType.CHANNEL),
            )
        val lookedUpIds = mutableListOf<Long>()
        val flow =
            buildModelFlow { chatId ->
                lookedUpIds.add(chatId)
                chatMap[chatId]
            }

        val chatForwarded =
            sampleMessage(
                id = 1L,
                chatId = 99L,
                forwardOrigin = TdApi.MessageOriginChat(10L, "FallbackSig"),
                paidReactorChatId = 30L,
            )
        val model1 = flow.toMessageModel(chatForwarded)
        assertEquals("Design Group", model1.forwardedFrom)
        assertEquals(1, model1.paidReactors.size)
        assertEquals("Supporter Channel", model1.paidReactors.first().senderName)
        assertEquals(listOf(10L, 30L), lookedUpIds)

        val channelForwarded =
            sampleMessage(
                id = 2L,
                chatId = 99L,
                forwardOrigin = TdApi.MessageOriginChannel(20L, 7L, "ChanSig"),
            )
        val model2 = flow.toMessageModel(channelForwarded)
        assertEquals("Release Notes", model2.forwardedFrom)
        assertEquals(listOf(10L, 30L, 20L), lookedUpIds)
    }

    @Test
    fun messageModelFlowPreservesFallbacksWhenFindChatByIdReturnsNull() {
        val flow = buildModelFlow { null }

        val chatWithSig = sampleMessage(1L, 99L, TdApi.MessageOriginChat(10L, "AuthorSig"))
        val chatBlankSig = sampleMessage(2L, 99L, TdApi.MessageOriginChat(10L, ""))
        val channelWithSig = sampleMessage(3L, 99L, TdApi.MessageOriginChannel(20L, 1L, "ChanSig"))
        val channelBlankSig = sampleMessage(4L, 99L, TdApi.MessageOriginChannel(20L, 1L, ""))
        val paidReactorMissing = sampleMessage(5L, 99L, paidReactorChatId = 30L)

        assertEquals("AuthorSig", flow.toMessageModel(chatWithSig).forwardedFrom)
        assertEquals("Chat", flow.toMessageModel(chatBlankSig).forwardedFrom)
        assertEquals("ChanSig", flow.toMessageModel(channelWithSig).forwardedFrom)
        assertEquals("Channel", flow.toMessageModel(channelBlankSig).forwardedFrom)
        assertEquals("", flow.toMessageModel(paidReactorMissing).paidReactors.first().senderName)
    }

    @Test
    fun messageListFlowResolvesPinnedIdsViaFindChatByIdAndHandlesNullChat() {
        val chat = sampleChat(100L, "Team", pinnedIds = listOf(1L))
        val lookedUpIds = mutableListOf<Long>()
        var mutatedPinnedIds: List<Long>? = null
        val messages = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
        val modelFlow = buildModelFlow(messages = messages) { null }
        val listFlow =
            buildListFlow(
                messages = messages,
                findChatById = { id ->
                    lookedUpIds.add(id)
                    if (id == 100L) chat else null
                },
                mutateChat = { _, transform ->
                    mutatedPinnedIds = transform(chat).pinnedMessageIds
                    true
                },
                toMessageModel = { msg -> modelFlow.toMessageModel(msg) },
            )

        listFlow.handleMessagesList(
            arrayOf(
                sampleMessage(id = 2L, chatId = 100L, isPinned = true),
                sampleMessage(id = 1L, chatId = 100L, isPinned = false),
            ),
        )

        assertEquals(listOf(100L), lookedUpIds)
        val merged = messages.value[100L].orEmpty()
        assertEquals(listOf(true, true), merged.map { it.isPinned })
        assertEquals(listOf(1L, 2L), mutatedPinnedIds)

        var nullMutateCalled = false
        val nullMessages = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
        val nullListFlow =
            buildListFlow(
                messages = nullMessages,
                findChatById = { null },
                mutateChat = { _, _ ->
                    nullMutateCalled = true
                    true
                },
                toMessageModel = { msg -> modelFlow.toMessageModel(msg) },
            )
        nullListFlow.handleMessagesList(
            arrayOf(
                sampleMessage(id = 2L, chatId = 100L, isPinned = true),
                sampleMessage(id = 1L, chatId = 100L, isPinned = false),
            ),
        )

        assertEquals(listOf(false, true), nullMessages.value[100L].orEmpty().map { it.isPinned })
        assertFalse(nullMutateCalled)
    }

    @Test
    fun secretChatFlowResolvesChatTypeViaFindChatByIdAndSkipsAdminCheckWhenNull() {
        val groupChat = sampleChat(500L, "Ops Group", ChatType.GROUP)
        val lookedUpIds = mutableListOf<Long>()
        val sentQueries = mutableListOf<Class<out TdApi.Function<*>>>()
        var reportedError: String? = null
        var resultSuccess: Boolean? = null
        var resultError: String? = null

        val groupFlow =
            buildSecretFlow(
                findChatById = { id ->
                    lookedUpIds.add(id)
                    if (id == 500L) groupChat else null
                },
                sendQuery = { query ->
                    sentQueries.add(query.javaClass)
                    when (query) {
                        is TdApi.GetMe -> TdApi.User().apply { id = 7L }
                        is TdApi.GetChatMember -> TdApi.ChatMember().apply { status = TdApi.ChatMemberStatusMember() }
                        else -> TdApi.Ok()
                    }
                },
                reportOperationError = { reportedError = it },
            )

        groupFlow.setSelfDestructTimer(500L, 3600) { success, err, _ ->
            resultSuccess = success
            resultError = err
        }

        assertEquals(listOf(500L), lookedUpIds)
        assertEquals(false, resultSuccess)
        assertEquals("Only administrators can change auto-delete timer in groups or channels", resultError)
        assertEquals(resultError, reportedError)
        assertFalse(sentQueries.contains(TdApi.SetChatMessageAutoDeleteTime::class.java))

        val nullQueries = mutableListOf<Class<out TdApi.Function<*>>>()
        var nullSuccess: Boolean? = null
        var nullAppliedSec = -1
        val nullFlow =
            buildSecretFlow(
                findChatById = { null },
                sendQuery = { query ->
                    nullQueries.add(query.javaClass)
                    TdApi.Ok()
                },
            )

        nullFlow.setSelfDestructTimer(500L, 3600) { success, err, sec ->
            nullSuccess = success
            assertNull(err)
            nullAppliedSec = sec
        }

        assertEquals(true, nullSuccess)
        assertEquals(3600, nullAppliedSec)
        assertEquals(listOf(TdApi.SetChatMessageAutoDeleteTime::class.java), nullQueries)
    }

    @Test
    fun benchmark500Chats50MessagePageScalesAsOMInsteadOfOMTimesC() {
        val chatCount = 500
        val messageCount = 50
        val chatMap = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>(chatCount))
        val chatList = ArrayList<ChatModel>(chatCount)
        for (i in 1..chatCount) {
            val id = i.toLong()
            val model = sampleChat(id, "Chat $i", if (i % 2 == 0) ChatType.CHANNEL else ChatType.GROUP)
            chatMap[id] = model
            chatList.add(model)
        }

        val targetChatId = chatCount.toLong()
        val page =
            Array(messageCount) { idx ->
                val msgId = (idx + 1).toLong()
                val originChatId = (chatCount - idx).toLong()
                val reactorChatId = (chatCount - ((idx + 17) % chatCount)).toLong()
                val origin: TdApi.MessageOrigin =
                    if (idx % 2 == 0) {
                        TdApi.MessageOriginChat(originChatId, "")
                    } else {
                        TdApi.MessageOriginChannel(originChatId, msgId, "")
                    }
                sampleMessage(msgId, targetChatId, origin, reactorChatId)
            }

        var linearComparisons = 0L
        val linearLookup: (Long) -> ChatModel? = { id ->
            var found: ChatModel? = null
            for (chat in chatList) {
                linearComparisons++
                if (chat.id == id) {
                    found = chat
                    break
                }
            }
            found
        }

        var mapLookups = 0L
        val mapLookup: (Long) -> ChatModel? = { id ->
            mapLookups++
            synchronized(chatMap) { chatMap[id] }
        }

        val (beforeOutput, beforeNs) = measurePageMerge(page, linearLookup)
        val beforeComparisons = linearComparisons

        val (afterOutput, afterNs) = measurePageMerge(page, mapLookup)
        val afterLookups = mapLookups

        assertEquals(beforeOutput, afterOutput)
        val expectedLookupsPerPage = 1L + 2L * messageCount
        assertEquals(expectedLookupsPerPage * BENCHMARK_TOTAL_RUNS, afterLookups)
        assertTrue(
            "Expected O(M) map lookups ($afterLookups) to be orders of magnitude smaller than O(M*C) linear comparisons ($beforeComparisons)",
            beforeComparisons > afterLookups * 100L,
        )
        println(
            "ChatMapLookupBenchmark (500 chats, 50 msgs, $BENCHMARK_TIMED_RUNS runs): " +
                "before(linear)=${beforeNs / 1_000_000.0}ms ($beforeComparisons comparisons), " +
                "after(chatMap)=${afterNs / 1_000_000.0}ms ($afterLookups lookups)",
        )
    }

    private fun measurePageMerge(
        page: Array<TdApi.Message>,
        findChatById: (Long) -> ChatModel?,
    ): Pair<List<MessageModel>, Long> {
        val messages = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
        val modelFlow = buildModelFlow(messages = messages, findChatById = findChatById)
        val listFlow =
            buildListFlow(
                messages = messages,
                findChatById = findChatById,
                toMessageModel = { msg -> modelFlow.toMessageModel(msg) },
            )
        repeat(BENCHMARK_WARMUP_RUNS) {
            messages.value = emptyMap()
            listFlow.handleMessagesList(page)
        }
        val startNs = System.nanoTime()
        repeat(BENCHMARK_TIMED_RUNS) {
            messages.value = emptyMap()
            listFlow.handleMessagesList(page)
        }
        val elapsedNs = System.nanoTime() - startNs
        return messages.value[page.first().chatId].orEmpty() to elapsedNs
    }

    private companion object {
        const val BENCHMARK_WARMUP_RUNS = 5
        const val BENCHMARK_TIMED_RUNS = 50
        const val BENCHMARK_TOTAL_RUNS = BENCHMARK_WARMUP_RUNS + BENCHMARK_TIMED_RUNS
    }
}
