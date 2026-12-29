package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

@OptIn(ExperimentalCoroutinesApi::class)
class UnreadJumpSearchAndOpsTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        scope = CoroutineScope(SupervisorJob() + testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildSearchFlow(
        client: Client?,
        messagesMap: Map<Long, List<MessageModel>> = emptyMap(),
    ): SearchFlow =
        SearchFlow(
            scope = scope,
            tdClient = { client },
            chatMap = mutableMapOf(),
            pendingChats = mutableMapOf(),
            messages = { messagesMap },
            resultHandler = Client.ResultHandler { },
            getSenderDisplayName = { "User" },
            extractMessageTextForMessage = { "" },
            formatTime = { "12:00" },
        )

    private fun sampleMessage(
        id: Long,
        chatId: Long = 500L,
        isOutbound: Boolean = false,
        containsUnreadMention: Boolean = false,
        unreadReactionCount: Int = 0,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = if (isOutbound) "You" else "Sam",
            text = "msg-$id",
            time = "14:15",
            isOutbound = isOutbound,
            status = MessageStatus.SENT,
            mediaType = MediaType.NONE,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    containsUnreadMention = containsUnreadMention,
                    unreadReactionCount = unreadReactionCount,
                ).orNullIfEmpty(),
        )

    @Test
    fun findNextUnreadMentionSendsTdLibSearchWithUnreadMentionFilter() {
        val mockClient = mock(Client::class.java)
        val flow = buildSearchFlow(client = mockClient)

        var resolvedId: Long? = null
        flow.findNextUnreadMention(chatId = 500L) { resolvedId = it }

        val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(reqCaptor.capture(), handlerCaptor.capture())

        val req = reqCaptor.value as TdApi.SearchChatMessages
        assertEquals(500L, req.chatId)
        assertTrue(req.filter is TdApi.SearchMessagesFilterUnreadMention)

        val tdMsg = TdApi.Message().apply { id = 777L }
        handlerCaptor.value.onResult(TdApi.FoundChatMessages(1, arrayOf(tdMsg), 0L))
        assertEquals(777L, resolvedId)
    }

    @Test
    fun findNextUnreadReactionSendsTdLibSearchWithUnreadReactionFilter() {
        val mockClient = mock(Client::class.java)
        val flow = buildSearchFlow(client = mockClient)

        var resolvedId: Long? = null
        flow.findNextUnreadReaction(chatId = 500L) { resolvedId = it }

        val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(reqCaptor.capture(), handlerCaptor.capture())

        val req = reqCaptor.value as TdApi.SearchChatMessages
        assertEquals(500L, req.chatId)
        assertTrue(req.filter is TdApi.SearchMessagesFilterUnreadReaction)

        val tdMsg = TdApi.Message().apply { id = 888L }
        handlerCaptor.value.onResult(TdApi.FoundChatMessages(1, arrayOf(tdMsg), 0L))
        assertEquals(888L, resolvedId)
    }

    @Test
    fun offlineFallbackFindsLoadedUnreadMentionAndReactionMessages() {
        val loaded =
            mapOf(
                500L to
                    listOf(
                        sampleMessage(id = 10L, containsUnreadMention = true),
                        sampleMessage(id = 20L, isOutbound = true, unreadReactionCount = 2),
                        sampleMessage(id = 30L, containsUnreadMention = true),
                    ),
            )
        val flow = buildSearchFlow(client = null, messagesMap = loaded)

        var mentionId: Long? = null
        var olderMentionId: Long? = null
        var reactionId: Long? = null
        var missingId: Long? = 999L

        flow.findNextUnreadMention(500L) { mentionId = it }
        flow.findNextUnreadMention(500L, fromMessageId = 30L) { olderMentionId = it }
        flow.findNextUnreadReaction(500L) { reactionId = it }
        flow.findNextUnreadMention(999L) { missingId = it }

        assertEquals(30L, mentionId)
        assertEquals(10L, olderMentionId)
        assertEquals(20L, reactionId)
        assertNull(missingId)
    }

    @Test
    fun readAllChatMentionsAndReactionsInvokeTdLibAndZeroLocalCounts() {
        val mockClient = mock(Client::class.java)
        val mockContext = mock(Context::class.java)
        var chat =
            ChatModel(
                id = 500L,
                title = "Engineering Group",
                lastMessage = "hi",
                time = "14:15",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "EG",
                unreadMentionCount = 3,
                unreadReactionCount = 2,
                unreadPollVoteCount = 4,
            )
        val opsFlow =
            ChatOpsFlow(
                scope = scope,
                tdClient = { mockClient },
                context = mockContext,
                resultHandler = Client.ResultHandler { },
                tag = "Test",
                messages = MutableStateFlow(emptyMap()),
                mutateChat = { id, transform ->
                    if (id == chat.id) {
                        chat = transform(chat)
                        true
                    } else {
                        false
                    }
                },
            )

        var mentionOk: Boolean? = null
        opsFlow.readAllChatMentions(500L) { mentionOk = it }
        assertEquals(0, chat.unreadMentionCount)
        assertEquals(2, chat.unreadReactionCount)

        val mentionReqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val mentionHandlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(mentionReqCaptor.capture(), mentionHandlerCaptor.capture())
        assertTrue(mentionReqCaptor.value is TdApi.ReadAllChatMentions)
        assertEquals(500L, (mentionReqCaptor.value as TdApi.ReadAllChatMentions).chatId)
        mentionHandlerCaptor.value.onResult(TdApi.Ok())
        assertEquals(true, mentionOk)

        var reactionOk: Boolean? = null
        opsFlow.readAllChatReactions(500L) { reactionOk = it }
        assertEquals(0, chat.unreadReactionCount)

        val allReqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val allHandlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, org.mockito.Mockito.times(2)).send(allReqCaptor.capture(), allHandlerCaptor.capture())
        val reactionReq = allReqCaptor.allValues[1]
        assertTrue(reactionReq is TdApi.ReadAllChatReactions)
        assertEquals(500L, (reactionReq as TdApi.ReadAllChatReactions).chatId)
        allHandlerCaptor.allValues[1].onResult(TdApi.Ok())
        assertEquals(true, reactionOk)

        var pollVoteOk: Boolean? = null
        opsFlow.readAllChatPollVotes(500L) { pollVoteOk = it }
        assertEquals(0, chat.unreadPollVoteCount)

        val pollReqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val pollHandlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, org.mockito.Mockito.times(3)).send(pollReqCaptor.capture(), pollHandlerCaptor.capture())
        val pollReq = pollReqCaptor.allValues[2]
        assertTrue(pollReq is TdApi.ReadAllChatPollVotes)
        assertEquals(500L, (pollReq as TdApi.ReadAllChatPollVotes).chatId)
        pollHandlerCaptor.allValues[2].onResult(TdApi.Ok())
        assertEquals(true, pollVoteOk)

        var zeroOk: Boolean? = null
        opsFlow.readAllChatPollVotes(0L) { zeroOk = it }
        assertEquals(false, zeroOk)
    }
}
