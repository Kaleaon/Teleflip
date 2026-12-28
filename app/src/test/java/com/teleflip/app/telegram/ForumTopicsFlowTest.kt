// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.ForumTopicNavPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class ForumTopicsFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val chatId = -1001234L

    @Before
    fun setUp() {
        setTestMainDispatcher(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleChat(
        activeTopicId: Long = 42L,
        activeTopicName: String = "Bug Reports",
    ): ChatModel =
        ChatModel(
            id = chatId,
            title = "Dev Forum",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "DF",
            isForum = true,
            activeTopicId = activeTopicId,
            activeTopicName = activeTopicName,
        )

    private fun createFlow(
        scope: TestScope,
        client: Client?,
        topicsCache: BoundedCache<Long, List<ForumTopicModel>>,
        manageRightsCache: BoundedCache<Long, Boolean> = BoundedCache(16),
        deleteRightsCache: BoundedCache<Long, Boolean> = BoundedCache(16),
        sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() },
        chatRef: MutableList<ChatModel> = mutableListOf(sampleChat()),
    ): ForumTopicsFlow =
        ForumTopicsFlow(
            scope = scope,
            tdClient = { client },
            sendQuery = sendQuery,
            reportOperationError = {},
            topicsCache = topicsCache,
            manageRightsCache = manageRightsCache,
            deleteRightsCache = deleteRightsCache,
            activeTopicId = { chatRef.first().activeTopicId },
            updateChat = { _, transform -> chatRef[0] = transform(chatRef.first()) },
        )

    @Test
    fun renameForumTopicSendsEditForumTopicAndUpdatesCacheAndHeader() =
        runTest(testDispatcher) {
            val client = mock(Client::class.java)
            val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(TdApi.Ok())
                null
            }.`when`(client).send(reqCaptor.capture(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] = listOf(ForumTopicModel(topicId = 42L, name = "Bug Reports"))
            val chatRef = mutableListOf(sampleChat(activeTopicId = 42L, activeTopicName = "Bug Reports"))
            val flow = createFlow(this, client, topicsCache, chatRef = chatRef)

            var resultName: String? = null
            var resultErr: String? = "unset"
            flow.renameForumTopic(chatId, 42L, "  Known Bugs  ") { name, err ->
                resultName = name
                resultErr = err
            }
            advanceUntilIdle()

            val sent = reqCaptor.value as TdApi.EditForumTopic
            assertEquals(chatId, sent.chatId)
            assertEquals(42, sent.forumTopicId)
            assertEquals("Known Bugs", sent.name)
            assertFalse(sent.editIconCustomEmoji)
            assertEquals(0L, sent.iconCustomEmojiId)
            assertEquals("Known Bugs", resultName)
            assertNull(resultErr)
            assertEquals("Known Bugs", topicsCache[chatId]?.first()?.name)
            assertEquals("Known Bugs", chatRef.first().activeTopicName)
        }

    @Test
    fun renameForumTopicRevertsCacheAndActiveNameOnError() =
        runTest(testDispatcher) {
            val client = mock(Client::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(TdApi.Error(400, "CHAT_ADMIN_REQUIRED"))
                null
            }.`when`(client).send(any(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] = listOf(ForumTopicModel(topicId = 42L, name = "Bug Reports"))
            val chatRef = mutableListOf(sampleChat(activeTopicId = 42L, activeTopicName = "Bug Reports"))
            val flow = createFlow(this, client, topicsCache, chatRef = chatRef)

            var resultName: String? = "unset"
            var resultErr: String? = null
            flow.renameForumTopic(chatId, 42L, "New Name") { name, err ->
                resultName = name
                resultErr = err
            }
            advanceUntilIdle()

            assertNull(resultName)
            assertEquals("CHAT_ADMIN_REQUIRED", resultErr)
            assertEquals("Bug Reports", topicsCache[chatId]?.first()?.name)
            assertEquals("Bug Reports", chatRef.first().activeTopicName)
        }

    @Test
    fun toggleForumTopicClosedUpdatesOptimisticallyAndRevertsOnError() =
        runTest(testDispatcher) {
            val client = mock(Client::class.java)
            var nextResponse: TdApi.Object = TdApi.Ok()
            val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(nextResponse)
                null
            }.`when`(client).send(reqCaptor.capture(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] = listOf(ForumTopicModel(topicId = 42L, name = "Bug Reports", isClosed = false))
            val flow = createFlow(this, client, topicsCache)

            var closedState = false
            var errMsg: String? = "unset"
            flow.toggleForumTopicClosed(chatId, 42L, currentClosed = false) { isClosed, err ->
                closedState = isClosed
                errMsg = err
            }
            advanceUntilIdle()

            val sent = reqCaptor.value as TdApi.ToggleForumTopicIsClosed
            assertEquals(chatId, sent.chatId)
            assertEquals(42, sent.forumTopicId)
            assertTrue(sent.isClosed)
            assertTrue(closedState)
            assertNull(errMsg)
            assertTrue(topicsCache[chatId]?.first()?.isClosed == true)

            // Now fail when trying to reopen
            nextResponse = TdApi.Error(403, "RIGHT_FORBIDDEN")
            flow.toggleForumTopicClosed(chatId, 42L, currentClosed = true) { isClosed, err ->
                closedState = isClosed
                errMsg = err
            }
            advanceUntilIdle()

            assertTrue(closedState)
            assertEquals("RIGHT_FORBIDDEN", errMsg)
            assertTrue(topicsCache[chatId]?.first()?.isClosed == true)
        }

    @Test
    fun deleteForumTopicRemovesFromCacheAndResetsActiveTopicOnOk() =
        runTest(testDispatcher) {
            val client = mock(Client::class.java)
            val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(TdApi.Ok())
                null
            }.`when`(client).send(reqCaptor.capture(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] =
                listOf(
                    ForumTopicModel(topicId = 1L, name = "General", isGeneral = true),
                    ForumTopicModel(topicId = 42L, name = "Spam"),
                )
            val chatRef = mutableListOf(sampleChat(activeTopicId = 42L, activeTopicName = "Spam"))
            val flow = createFlow(this, client, topicsCache, chatRef = chatRef)

            var deleted = false
            var errMsg: String? = "unset"
            flow.deleteForumTopic(chatId, 42L) { ok, err ->
                deleted = ok
                errMsg = err
            }
            advanceUntilIdle()

            val sent = reqCaptor.value as TdApi.DeleteForumTopic
            assertEquals(chatId, sent.chatId)
            assertEquals(42, sent.forumTopicId)
            assertTrue(deleted)
            assertNull(errMsg)
            assertEquals(listOf(1L), topicsCache[chatId]?.map { it.topicId })
            assertEquals(ForumTopicNavPolicy.ALL_TOPICS_ID, chatRef.first().activeTopicId)
            assertEquals("", chatRef.first().activeTopicName)
        }

    @Test
    fun deleteForumTopicKeepsCacheIntactOnError() =
        runTest(testDispatcher) {
            val client = mock(Client::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(TdApi.Error(403, "DELETE_FORBIDDEN"))
                null
            }.`when`(client).send(any(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] = listOf(ForumTopicModel(topicId = 42L, name = "Spam"))
            val chatRef = mutableListOf(sampleChat(activeTopicId = 42L, activeTopicName = "Spam"))
            val flow = createFlow(this, client, topicsCache, chatRef = chatRef)

            var deleted = true
            var errMsg: String? = null
            flow.deleteForumTopic(chatId, 42L) { ok, err ->
                deleted = ok
                errMsg = err
            }
            advanceUntilIdle()

            assertFalse(deleted)
            assertEquals("DELETE_FORBIDDEN", errMsg)
            assertEquals(listOf(42L), topicsCache[chatId]?.map { it.topicId })
            assertEquals(42L, chatRef.first().activeTopicId)
        }

    @Test
    fun readAllForumTopicMentionsSendsRequestZeroesCacheAndRestoresOnError() =
        runTest(testDispatcher) {
            // Slice 568: explicit clear only; the
            // other topic's mentions stay untouched and
            // a TDLib refusal restores the count.
            val client = mock(Client::class.java)
            var nextResponse: TdApi.Object = TdApi.Ok()
            val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(nextResponse)
                null
            }.`when`(client).send(reqCaptor.capture(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] =
                listOf(
                    ForumTopicModel(topicId = 1L, name = "General", unreadMentionCount = 2),
                    ForumTopicModel(topicId = 42L, name = "Bug Reports", unreadMentionCount = 3),
                )
            val flow = createFlow(this, client, topicsCache)

            var ok: Boolean? = null
            flow.readAllForumTopicMentions(chatId, 42L) { ok = it }
            advanceUntilIdle()

            val sent = reqCaptor.value as TdApi.ReadAllForumTopicMentions
            assertEquals(chatId, sent.chatId)
            assertEquals(42, sent.forumTopicId)
            assertEquals(true, ok)
            assertEquals(2, topicsCache[chatId]?.get(0)?.unreadMentionCount)
            assertEquals(0, topicsCache[chatId]?.get(1)?.unreadMentionCount)

            topicsCache[chatId] =
                topicsCache[chatId].orEmpty().map {
                    if (it.topicId == 42L) it.copy(unreadMentionCount = 5) else it
                }
            nextResponse = TdApi.Error(403, "RIGHT_FORBIDDEN")
            flow.readAllForumTopicMentions(chatId, 42L) { ok = it }
            advanceUntilIdle()
            assertEquals(false, ok)
            assertEquals(5, topicsCache[chatId]?.get(1)?.unreadMentionCount)

            // Zero ids are refused without a send.
            flow.readAllForumTopicMentions(0L, 42L) { ok = it }
            assertEquals(false, ok)
            flow.readAllForumTopicMentions(chatId, 0L) { ok = it }
            assertEquals(false, ok)
        }

    @Test
    fun readAllForumTopicReactionsSendsRequestZeroesCacheAndRestoresOnError() =
        runTest(testDispatcher) {
            // Slice 569: explicit clear only; the
            // other topic's reactions stay untouched and
            // a TDLib refusal restores the count.
            val client = mock(Client::class.java)
            var nextResponse: TdApi.Object = TdApi.Ok()
            val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(nextResponse)
                null
            }.`when`(client).send(reqCaptor.capture(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] =
                listOf(
                    ForumTopicModel(topicId = 1L, name = "General", unreadReactionCount = 2),
                    ForumTopicModel(topicId = 42L, name = "Bug Reports", unreadReactionCount = 3),
                )
            val flow = createFlow(this, client, topicsCache)

            var ok: Boolean? = null
            flow.readAllForumTopicReactions(chatId, 42L) { ok = it }
            advanceUntilIdle()

            val sent = reqCaptor.value as TdApi.ReadAllForumTopicReactions
            assertEquals(chatId, sent.chatId)
            assertEquals(42, sent.forumTopicId)
            assertEquals(true, ok)
            assertEquals(2, topicsCache[chatId]?.get(0)?.unreadReactionCount)
            assertEquals(0, topicsCache[chatId]?.get(1)?.unreadReactionCount)

            topicsCache[chatId] =
                topicsCache[chatId].orEmpty().map {
                    if (it.topicId == 42L) it.copy(unreadReactionCount = 5) else it
                }
            nextResponse = TdApi.Error(403, "RIGHT_FORBIDDEN")
            flow.readAllForumTopicReactions(chatId, 42L) { ok = it }
            advanceUntilIdle()
            assertEquals(false, ok)
            assertEquals(5, topicsCache[chatId]?.get(1)?.unreadReactionCount)

            // Zero ids are refused without a send.
            flow.readAllForumTopicReactions(0L, 42L) { ok = it }
            assertEquals(false, ok)
            flow.readAllForumTopicReactions(chatId, 0L) { ok = it }
            assertEquals(false, ok)
        }

    @Test
    fun readAllForumTopicPollVotesSendsRequestZeroesCacheAndRestoresOnError() =
        runTest(testDispatcher) {
            // Slice 567: explicit clear only; the
            // other topic's votes stay untouched and
            // a TDLib refusal restores the count.
            val client = mock(Client::class.java)
            var nextResponse: TdApi.Object = TdApi.Ok()
            val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                handler.onResult(nextResponse)
                null
            }.`when`(client).send(reqCaptor.capture(), any())

            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            topicsCache[chatId] =
                listOf(
                    ForumTopicModel(topicId = 1L, name = "General", unreadPollVoteCount = 2),
                    ForumTopicModel(topicId = 42L, name = "Bug Reports", unreadPollVoteCount = 3),
                )
            val flow = createFlow(this, client, topicsCache)

            var ok: Boolean? = null
            flow.readAllForumTopicPollVotes(chatId, 42L) { ok = it }
            advanceUntilIdle()

            val sent = reqCaptor.value as TdApi.ReadAllForumTopicPollVotes
            assertEquals(chatId, sent.chatId)
            assertEquals(42, sent.forumTopicId)
            assertEquals(true, ok)
            assertEquals(2, topicsCache[chatId]?.get(0)?.unreadPollVoteCount)
            assertEquals(0, topicsCache[chatId]?.get(1)?.unreadPollVoteCount)

            topicsCache[chatId] =
                topicsCache[chatId].orEmpty().map {
                    if (it.topicId == 42L) it.copy(unreadPollVoteCount = 5) else it
                }
            nextResponse = TdApi.Error(403, "RIGHT_FORBIDDEN")
            flow.readAllForumTopicPollVotes(chatId, 42L) { ok = it }
            advanceUntilIdle()
            assertEquals(false, ok)
            assertEquals(5, topicsCache[chatId]?.get(1)?.unreadPollVoteCount)

            // Zero ids are refused without a send.
            flow.readAllForumTopicPollVotes(0L, 42L) { ok = it }
            assertEquals(false, ok)
            flow.readAllForumTopicPollVotes(chatId, 0L) { ok = it }
            assertEquals(false, ok)
        }

    @Test
    fun loadForumTopicsCachesBothRightsAndMapsIsOutgoing() =
        runTest(testDispatcher) {
            val client = mock(Client::class.java)
            doAnswer { invocation ->
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                val info =
                    TdApi.ForumTopicInfo().apply {
                        this.chatId = this@ForumTopicsFlowTest.chatId
                        this.forumTopicId = 42
                        this.name = "My Topic"
                        this.isOutgoing = true
                        this.isClosed = false
                        this.isGeneral = false
                        this.isHidden = false
                    }
                val tdTopic =
                    TdApi.ForumTopic().apply {
                        this.info = info
                        this.unreadCount = 2
                        this.isPinned = false
                    }
                handler.onResult(TdApi.ForumTopics(1, arrayOf(tdTopic), 0, 0L, 0))
                null
            }.`when`(client).send(any(), any())

            val adminRights =
                TdApi.ChatAdministratorRights().apply {
                    canManageTopics = true
                    canDeleteMessages = false
                }
            val topicsCache = BoundedCache<Long, List<ForumTopicModel>>(16)
            val manageRightsCache = BoundedCache<Long, Boolean>(16)
            val deleteRightsCache = BoundedCache<Long, Boolean>(16)
            val flow =
                createFlow(
                    scope = this,
                    client = client,
                    topicsCache = topicsCache,
                    manageRightsCache = manageRightsCache,
                    deleteRightsCache = deleteRightsCache,
                    sendQuery = { req ->
                        when (req) {
                            is TdApi.GetMe -> TdApi.User().apply { id = 77L }
                            is TdApi.GetChatMember ->
                                TdApi.ChatMember().apply {
                                    status = TdApi.ChatMemberStatusAdministrator(false, adminRights)
                                }
                            else -> TdApi.Ok()
                        }
                    },
                )

            var loaded: List<ForumTopicModel> = emptyList()
            flow.loadForumTopics(chatId) { loaded = it }
            advanceUntilIdle()

            assertEquals(1, loaded.size)
            assertTrue(loaded.first().isOutgoing)
            val rights = flow.forumTopicRights(chatId)
            assertEquals(true, rights.canManageTopics)
            assertEquals(false, rights.canDeleteMessages)
        }
}
