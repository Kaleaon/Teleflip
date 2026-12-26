package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.AvailableMessageSender
import com.teleflip.app.model.ChatMessageSenderInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageSenderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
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
class SendAsFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleChat(id: Long = -1001L): ChatModel =
        ChatModel(
            id = id,
            title = "Tech News Discussion",
            lastMessage = "Hi",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "TN",
            secondaryMetadata =
                ChatSecondaryMetadata(
                    hasMessageSenderChoice = true,
                    messageSenderInfo = ChatMessageSenderInfo(userId = 42L, displayName = "Alex Mercer"),
                ),
        )

    @Test
    fun getChatAvailableMessageSenders_mapsUserChannelAnonymousAndPremiumAndResolvesUncached() =
        runTest(testDispatcher) {
            val mockClient = mock(Client::class.java)
            val mockContext = mock(Context::class.java)
            val targetChatId = -1001L
            val channelId = -2002L
            val premiumChannelId = -3003L

            val flow =
                ChatOpsFlow(
                    scope = this,
                    tdClient = { mockClient },
                    context = mockContext,
                    resultHandler = Client.ResultHandler {},
                    tag = "Test",
                    messages = MutableStateFlow(emptyMap()),
                    mutateChat = { _, _ -> false },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChatAvailableMessageSenders ->
                                TdApi.ChatMessageSenders(
                                    arrayOf(
                                        TdApi.ChatMessageSender(TdApi.MessageSenderUser(42L), false),
                                        TdApi.ChatMessageSender(TdApi.MessageSenderChat(channelId), false),
                                        TdApi.ChatMessageSender(TdApi.MessageSenderChat(targetChatId), false),
                                        TdApi.ChatMessageSender(TdApi.MessageSenderChat(premiumChannelId), true),
                                    ),
                                )
                            is TdApi.GetChat ->
                                TdApi.Chat().apply {
                                    id = fn.chatId
                                    title =
                                        when (fn.chatId) {
                                            targetChatId -> "Tech News Discussion"
                                            premiumChannelId -> "Retro Tech Blog"
                                            else -> ""
                                        }
                                }
                            else -> TdApi.Error(500, "Unexpected")
                        }
                    },
                    resolveCachedSenderName = { sender ->
                        when (sender) {
                            is TdApi.MessageSenderUser -> if (sender.userId == 42L) "Alex Mercer" else ""
                            is TdApi.MessageSenderChat -> if (sender.chatId == channelId) "FlipPhone Daily" else ""
                            else -> ""
                        }
                    },
                ).apply {
                    ioDispatcher = testDispatcher
                }

            var received: List<AvailableMessageSender>? = null
            var receivedError: String? = "unset"
            flow.getChatAvailableMessageSenders(targetChatId) { list, err ->
                received = list
                receivedError = err
            }

            assertNull(receivedError)
            assertNotNull(received)
            assertEquals(4, received!!.size)

            assertEquals(42L, received!![0].userId)
            assertEquals("Alex Mercer", received!![0].displayName)
            assertEquals(MessageSenderKind.PERSONAL, received!![0].kind)
            assertFalse(received!![0].needsPremium)

            assertEquals(channelId, received!![1].chatId)
            assertEquals("FlipPhone Daily", received!![1].displayName)
            assertEquals(MessageSenderKind.CHANNEL, received!![1].kind)

            assertEquals(targetChatId, received!![2].chatId)
            assertEquals("Tech News Discussion", received!![2].displayName)
            assertEquals(MessageSenderKind.ANONYMOUS_ADMIN, received!![2].kind)

            assertEquals(premiumChannelId, received!![3].chatId)
            assertEquals("Retro Tech Blog", received!![3].displayName)
            assertEquals(MessageSenderKind.CHANNEL, received!![3].kind)
            assertTrue(received!![3].needsPremium)
        }

    @Test
    fun getChatAvailableMessageSenders_returnsErrorWithoutMutating() =
        runTest(testDispatcher) {
            val mockClient = mock(Client::class.java)
            val mockContext = mock(Context::class.java)
            val flow =
                ChatOpsFlow(
                    scope = this,
                    tdClient = { mockClient },
                    context = mockContext,
                    resultHandler = Client.ResultHandler {},
                    tag = "Test",
                    messages = MutableStateFlow(emptyMap()),
                    mutateChat = { _, _ -> false },
                    sendQuery = { TdApi.Error(400, "CHAT_SEND_AS_FORBIDDEN") },
                ).apply {
                    ioDispatcher = testDispatcher
                }

            var received: List<AvailableMessageSender>? = emptyList()
            var receivedError: String? = null
            flow.getChatAvailableMessageSenders(-1001L) { list, err ->
                received = list
                receivedError = err
            }

            assertNull(received)
            assertEquals("CHAT_SEND_AS_FORBIDDEN", receivedError)
        }

    @Test
    fun setChatMessageSender_updatesChatModelAndFlushesOnOk() =
        runTest(testDispatcher) {
            val mockClient = mock(Client::class.java)
            val mockContext = mock(Context::class.java)
            var current = sampleChat(-1001L)
            var flushed = false
            var capturedQuery: TdApi.SetChatMessageSender? = null

            val flow =
                ChatOpsFlow(
                    scope = this,
                    tdClient = { mockClient },
                    context = mockContext,
                    resultHandler = Client.ResultHandler {},
                    tag = "Test",
                    messages = MutableStateFlow(emptyMap()),
                    mutateChat = { id, transform ->
                        if (id == current.id) {
                            current = transform(current)
                            true
                        } else {
                            false
                        }
                    },
                    flushChatListNow = { flushed = true },
                    sendQuery = { fn ->
                        if (fn is TdApi.SetChatMessageSender) {
                            capturedQuery = fn
                            TdApi.Ok()
                        } else {
                            TdApi.Error(500, "Unexpected")
                        }
                    },
                ).apply {
                    ioDispatcher = testDispatcher
                }

            val channel =
                AvailableMessageSender(
                    chatId = -2002L,
                    displayName = "FlipPhone Daily",
                    kind = MessageSenderKind.CHANNEL,
                )
            var okResult = false
            var errResult: String? = "unset"
            flow.setChatMessageSender(-1001L, channel) { ok, err ->
                okResult = ok
                errResult = err
            }

            assertTrue(okResult)
            assertNull(errResult)
            assertTrue(flushed)
            assertNotNull(capturedQuery)
            assertEquals(-1001L, capturedQuery!!.chatId)
            assertTrue(capturedQuery!!.messageSenderId is TdApi.MessageSenderChat)
            assertEquals(-2002L, (capturedQuery!!.messageSenderId as TdApi.MessageSenderChat).chatId)

            assertTrue(current.hasMessageSenderChoice)
            assertEquals(0L, current.messageSenderUserId)
            assertEquals(-2002L, current.messageSenderChatId)
            assertEquals("FlipPhone Daily", current.messageSenderName)
        }

    @Test
    fun extractMessageSenderIdentity_handlesUserChatAnonymousCarryOverAndNull() {
        val existing = sampleChat(-1001L)

        val userIdentity =
            extractMessageSenderIdentity(
                sender = TdApi.MessageSenderUser(42L),
                existingModel = existing,
                targetChatId = -1001L,
                resolveCachedSenderName = { "" },
            )
        assertTrue(userIdentity.hasChoice)
        assertEquals(42L, userIdentity.userId)
        assertEquals(0L, userIdentity.chatId)
        assertEquals("Alex Mercer", userIdentity.displayName)

        val anonIdentity =
            extractMessageSenderIdentity(
                sender = TdApi.MessageSenderChat(-1001L),
                existingModel = existing,
                targetChatId = -1001L,
                fallbackChatTitle = "Tech News Discussion",
                resolveCachedSenderName = { "" },
            )
        assertTrue(anonIdentity.hasChoice)
        assertEquals(0L, anonIdentity.userId)
        assertEquals(-1001L, anonIdentity.chatId)
        assertEquals("Tech News Discussion", anonIdentity.displayName)

        val cleared =
            extractMessageSenderIdentity(
                sender = null,
                existingModel = existing,
                targetChatId = -1001L,
            )
        assertFalse(cleared.hasChoice)
        assertEquals(0L, cleared.userId)
        assertEquals(0L, cleared.chatId)
        assertEquals("", cleared.displayName)
    }

    @Test
    fun cachedChat_roundTripsMessageSenderInfoAndLegacyDefaults() {
        val model =
            sampleChat(-1001L).withSecondaryMetadata {
                it.copy(
                    hasMessageSenderChoice = true,
                    messageSenderInfo =
                        ChatMessageSenderInfo(
                            userId = 0L,
                            chatId = -2002L,
                            displayName = "FlipPhone Daily",
                        ),
                )
            }
        val cached = com.teleflip.app.storage.CachedChat.fromModel(model)
        val encoded = com.teleflip.app.storage.ChatCacheCodec.encodeChat(cached)
        val decoded = com.teleflip.app.storage.ChatCacheCodec.decodeChat(encoded)

        assertNotNull(decoded)
        assertTrue(decoded!!.hasMessageSenderChoice)
        assertEquals(0L, decoded.messageSenderUserId)
        assertEquals(-2002L, decoded.messageSenderChatId)
        assertEquals("FlipPhone Daily", decoded.messageSenderName)

        val restored = decoded.toModel()
        assertTrue(restored.hasMessageSenderChoice)
        assertEquals(0L, restored.messageSenderUserId)
        assertEquals(-2002L, restored.messageSenderChatId)
        assertEquals("FlipPhone Daily", restored.messageSenderName)
    }
}
