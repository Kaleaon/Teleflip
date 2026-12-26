package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DirectMessagesTopicModel
import com.teleflip.app.model.GroupSettingsPolicy
import com.teleflip.app.model.SlowModeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class DirectMessagesTopicsFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadDirectMessagesTopicsCachesUpdatesResolvesSendersAndSorts() {
        val client = mock(Client::class.java)
        val chatMap = mutableMapOf<Long, ChatModel>()
        val userCache = BoundedCache<Long, TdApi.User>(16)
        lateinit var flow: DirectMessagesTopicsFlow
        val sentQueries = mutableListOf<TdApi.Function<*>>()

        flow =
            DirectMessagesTopicsFlow(
                scope = CoroutineScope(testDispatcher),
                tdClient = { client },
                sendQuery = { query ->
                    sentQueries.add(query)
                    when (query) {
                        is TdApi.LoadDirectMessagesChatTopics -> {
                            flow.applyDirectMessagesTopicUpdate(
                                TdApi.DirectMessagesChatTopic().apply {
                                    chatId = -100500L
                                    id = 101L
                                    senderId = TdApi.MessageSenderUser(10L)
                                    order = 200L
                                    unreadCount = 2L
                                    lastMessage =
                                        TdApi.Message().apply {
                                            date = 1_700_000_200
                                            isOutgoing = false
                                            content = TdApi.MessageText(TdApi.FormattedText("Sponsor question", emptyArray()), null, null)
                                        }
                                },
                            )
                            flow.applyDirectMessagesTopicUpdate(
                                TdApi.DirectMessagesChatTopic().apply {
                                    chatId = -100500L
                                    id = 102L
                                    senderId = TdApi.MessageSenderUser(20L)
                                    order = 100L
                                    unreadCount = 0L
                                    lastMessage =
                                        TdApi.Message().apply {
                                            date = 1_700_000_100
                                            isOutgoing = true
                                            content = TdApi.MessageText(TdApi.FormattedText("Sure, send the draft", emptyArray()), null, null)
                                        }
                                },
                            )
                            TdApi.Ok()
                        }
                        is TdApi.GetUser ->
                            TdApi.User().apply {
                                id = query.userId
                                firstName = if (query.userId == 10L) "Alex" else "Samir"
                                lastName = if (query.userId == 10L) "Rivera" else "Patel"
                            }
                        else -> TdApi.Ok()
                    }
                },
                reportOperationError = {},
                chatMap = chatMap,
                userCache = userCache,
                cacheCreatedChat = { tdChat -> stubChatModel(tdChat.id, tdChat.title.orEmpty()) },
                updateChat = { _, _ -> },
                extractMessageText = { msg -> (msg?.content as? TdApi.MessageText)?.text?.text.orEmpty() },
            )

        var loaded: List<DirectMessagesTopicModel> = emptyList()
        var err: String? = "unset"
        flow.loadDirectMessagesTopics(-100500L) { topics, error ->
            loaded = topics
            err = error
        }

        assertNull(err)
        assertTrue(sentQueries.any { it is TdApi.LoadDirectMessagesChatTopics })
        assertEquals(2, loaded.size)
        assertEquals("Alex Rivera", loaded[0].senderName)
        assertEquals(2, loaded[0].unreadCount)
        assertEquals("Sponsor question", loaded[0].lastMessagePreview)
        assertFalse(loaded[0].lastMessageIsOutgoing)
        assertEquals("Samir Patel", loaded[1].senderName)
        assertTrue(loaded[1].lastMessageIsOutgoing)

        // Order == 0 removes topic from cache
        flow.applyDirectMessagesTopicUpdate(
            TdApi.DirectMessagesChatTopic().apply {
                chatId = -100500L
                id = 101L
                order = 0L
            },
        )
        assertEquals(listOf(102L), flow.cachedTopics(-100500L).map { it.topicId })
    }

    @Test
    fun openChannelDirectMessagesResolvesLinkedChatAndSeedsStarPrice() {
        val client = mock(Client::class.java)
        val chatMap = mutableMapOf<Long, ChatModel>()
        var updatedStars: Pair<Long, Long>? = null

        val flow =
            DirectMessagesTopicsFlow(
                scope = CoroutineScope(testDispatcher),
                tdClient = { client },
                sendQuery = { query ->
                    when (query) {
                        is TdApi.GetChat ->
                            if (query.chatId == -1001L) {
                                TdApi.Chat().apply {
                                    id = -1001L
                                    title = "Tech Daily"
                                    type = TdApi.ChatTypeSupergroup(501L, true)
                                }
                            } else {
                                TdApi.Chat().apply {
                                    id = -2002L
                                    title = "Tech Daily"
                                    type = TdApi.ChatTypeSupergroup(602L, false)
                                }
                            }
                        is TdApi.GetSupergroupFullInfo ->
                            if (query.supergroupId == 501L) {
                                TdApi.SupergroupFullInfo().apply { directMessagesChatId = -2002L }
                            } else {
                                TdApi.SupergroupFullInfo().apply { outgoingPaidMessageStarCount = 25L }
                            }
                        is TdApi.GetSupergroup ->
                            TdApi.Supergroup().apply {
                                id = 602L
                                isDirectMessagesGroup = true
                                isAdministeredDirectMessagesGroup = false
                                paidMessageStarCount = 25L
                            }
                        else -> TdApi.Ok()
                    }
                },
                reportOperationError = {},
                chatMap = chatMap,
                userCache = BoundedCache(8),
                cacheCreatedChat = { tdChat -> stubChatModel(tdChat.id, tdChat.title.orEmpty()) },
                updateChat = { id, transform -> chatMap[id]?.let { chatMap[id] = transform(it) } },
                extractMessageText = { "" },
                updateOutgoingPaidMessageStarCount = { chatId, stars -> updatedStars = chatId to stars },
            )

        var opened: ChatModel? = null
        var error: String? = "unset"
        flow.openChannelDirectMessages(-1001L) { chat, err ->
            opened = chat
            error = err
        }

        assertNull(error)
        assertNotNull(opened)
        assertEquals(-2002L, opened?.id)
        assertTrue(opened?.isDirectMessagesGroup == true)
        assertEquals(25L, opened?.paidMessageStarCount)
        assertEquals(-2002L to 25L, updatedStars)
    }

    @Test
    fun messageLoadAndSendFlowsUseDirectMessagesTopicApisForAdministeredGroups() {
        val sentRequests = mutableListOf<TdApi.Function<*>>()
        val client = mock(Client::class.java)
        org.mockito.Mockito.`when`(
            client.send(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
            ),
        ).thenAnswer { inv ->
            sentRequests.add(inv.getArgument(0))
            Unit
        }

        val chat =
            stubChatModel(-2002L, "Tech Daily")
                .copy(
                    activeTopicId = 777L,
                    activeTopicName = "Alex Rivera",
                )
                .withSecondaryMetadata { m ->
                    m.copy(
                        isDirectMessagesGroup = true,
                        isAdministeredDirectMessagesGroup = true,
                    )
                }
        val chatMap = mutableMapOf(-2002L to chat)

        val loadFlow =
            MessageLoadFlow(
                tdClient = { client },
                resultHandler = Client.ResultHandler {},
                sendQuery = { TdApi.Ok() },
                mutateChat = { _, _ -> false },
                chatMap = chatMap,
                userCache = BoundedCache(8),
                pinnedSeedCacheLimit = 8,
            )
        loadFlow.loadMessages(-2002L, fromMessageId = 10L, limit = 20)

        val historyReq = sentRequests.filterIsInstance<TdApi.GetDirectMessagesChatTopicHistory>().firstOrNull()
        assertNotNull(historyReq)
        assertEquals(-2002L, historyReq?.chatId)
        assertEquals(777L, historyReq?.topicId)

        val sendFlow =
            MessageSendFlow(
                tdClient = { client },
                chatMap = chatMap,
                slowModeStates = MutableStateFlow(emptyMap<Long, SlowModeState>()),
                forumTopicSendRefusal = { null },
                saveChatDraft = { _, _ -> },
                updateSlowModeCooldown = { _, _ -> },
                parseFormattedText = { text -> TdApi.FormattedText(text, emptyArray()) },
                createSendOptions = { _, _, _, _ -> TdApi.MessageSendOptions() },
                reportOperationError = {},
                tag = "Test",
            )
        sendFlow.sendMessage(-2002L, "Reply to Alex")

        val sendReq = sentRequests.filterIsInstance<TdApi.SendMessage>().firstOrNull()
        assertNotNull(sendReq)
        val topic = sendReq?.topicId as? TdApi.MessageTopicDirectMessages
        assertNotNull(topic)
        assertEquals(777L, topic?.directMessagesChatTopicId)
    }

    @Test
    fun groupSettingsFlowLoadsAndUpdatesChannelDirectMessages() {
        val client = mock(Client::class.java)
        val sentQueries = mutableListOf<TdApi.Function<*>>()
        var directMessagesUpdated: Pair<Long, Boolean>? = null

        val flow =
            GroupSettingsFlow(
                scope = CoroutineScope(testDispatcher),
                tdClient = { client },
                sendQuery = { query ->
                    sentQueries.add(query)
                    fakeGroupSettingsQuery(query)
                },
                onDirectMessagesUpdated = { chatId, enabled -> directMessagesUpdated = chatId to enabled },
            )

        var settings: GroupSettingsPolicy.Settings? = null
        flow.loadGroupSettings(-1001L) { loaded, _ -> settings = loaded }
        assertNotNull(settings)
        assertTrue(settings?.capabilities?.canManageDirectMessages == true)
        assertTrue(settings?.directMessages?.isEnabled == true)
        assertEquals(25L, settings?.directMessages?.paidMessageStarCount)
        assertEquals(-2002L, settings?.directMessages?.directMessagesChatId)

        var okResult = false
        flow.setDirectMessagesGroup(-1001L, isEnabled = true, paidMessageStarCount = 50L) { ok, _ ->
            okResult = ok
        }
        assertTrue(okResult)
        val setReq = sentQueries.filterIsInstance<TdApi.SetChatDirectMessagesGroup>().firstOrNull()
        assertNotNull(setReq)
        assertEquals(-1001L, setReq?.chatId)
        assertTrue(setReq?.isEnabled == true)
        assertEquals(50L, setReq?.paidMessageStarCount)
        assertEquals(-1001L to true, directMessagesUpdated)

        var invalidErr: String? = null
        flow.setDirectMessagesGroup(-1001L, isEnabled = true, paidMessageStarCount = 10_001L) { ok, err ->
            assertFalse(ok)
            invalidErr = err
        }
        assertNotNull(invalidErr)
    }

    private fun fakeGroupSettingsQuery(query: TdApi.Function<*>): TdApi.Object =
        when (query) {
            is TdApi.GetChat -> fakeChat(query.chatId)
            is TdApi.GetSupergroup -> fakeSupergroup(query.supergroupId)
            is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { directMessagesChatId = -2002L }
            is TdApi.GetMe -> TdApi.User().apply { id = 1L }
            is TdApi.GetChatMember -> fakeDirectMessagesAdminMember()
            else -> TdApi.Ok()
        }

    private fun fakeChat(chatId: Long): TdApi.Chat {
        val chat = TdApi.Chat()
        chat.id = chatId
        chat.title = "Tech Daily"
        chat.type =
            if (chatId == -1001L) {
                TdApi.ChatTypeSupergroup(501L, true)
            } else {
                TdApi.ChatTypeSupergroup(602L, false)
            }
        return chat
    }

    private fun fakeSupergroup(supergroupId: Long): TdApi.Supergroup {
        val sg = TdApi.Supergroup()
        sg.id = supergroupId
        if (supergroupId == 501L) {
            sg.isChannel = true
            sg.hasDirectMessagesGroup = true
        } else {
            sg.isDirectMessagesGroup = true
            sg.paidMessageStarCount = 25L
        }
        return sg
    }

    private fun fakeDirectMessagesAdminMember(): TdApi.ChatMember {
        val rights = TdApi.ChatAdministratorRights()
        rights.canManageDirectMessages = true
        val status = TdApi.ChatMemberStatusAdministrator()
        status.rights = rights
        val member = TdApi.ChatMember()
        member.status = status
        return member
    }

    private fun stubChatModel(
        id: Long,
        title: String,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "TD",
        )
}
