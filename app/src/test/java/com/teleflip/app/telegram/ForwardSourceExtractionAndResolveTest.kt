package com.teleflip.app.telegram

import android.os.Looper
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.resolveForTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ForwardSourceExtractionAndResolveTest {
    private val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })

    private fun createModelFlow(
        chats: Map<Long, ChatModel> = emptyMap(),
        users: Map<Long, TdApi.User> = emptyMap(),
    ): MessageModelFlow {
        val userCache = BoundedCache<Long, TdApi.User>(16)
        users.forEach { (id, user) -> userCache[id] = user }
        return MessageModelFlow(
            messages = MutableStateFlow(emptyMap<Long, List<MessageModel>>()),
            findChatById = { chats[it] },
            availableMessageEffectIds = MutableStateFlow(emptyList()),
            messageExtractFlow = extractFlow,
            extractMediaFileInfo = { Pair(0, null) },
            extractLinkPreview = { null },
            fileReferenceIndex = FileReferenceIndex(),
            downloadedFilePaths = BoundedCache(16),
            userCache = userCache,
            messageEffectCache = BoundedCache(16),
            messageEffectPending = mutableSetOf(),
            lastReadOutboxIds = BoundedCache(16),
            replacedMessageIds = BoundedCache(16),
            pollMessageIds = BoundedCache(16),
            tdClient = { null },
            resultHandler = Client.ResultHandler {},
            getSenderDisplayName = { "You" },
            formatTime = { "14:22" },
        )
    }

    private fun tdMessage(forwardInfo: TdApi.MessageForwardInfo?): TdApi.Message =
        TdApi.Message().apply {
            id = 500L
            chatId = 1L
            date = 1700000000
            content = TdApi.MessageText(TdApi.FormattedText("Forwarded body", emptyArray()), null, null)
            this.forwardInfo = forwardInfo
        }

    @Test
    fun extractsForwardSourceChatAndMessageIdsFirstForSavedMessages() {
        val flow =
            createModelFlow(
                users =
                    mapOf(
                        42L to
                            TdApi.User().apply {
                                id = 42L
                                firstName = "Alice"
                                lastName = ""
                            },
                    ),
            )
        val forwardInfo =
            TdApi.MessageForwardInfo().apply {
                origin = TdApi.MessageOriginUser(42L)
                source =
                    TdApi.ForwardSource().apply {
                        chatId = -100111222L
                        messageId = 888L
                    }
            }

        val model = flow.toMessageModel(tdMessage(forwardInfo))
        assertEquals("Alice", model.forwardedFrom)
        assertEquals(-100111222L, model.forwardSourceChatId)
        assertEquals(888L, model.forwardSourceMessageId)
        assertEquals(42L, model.forwardOriginUserId)
    }

    @Test
    fun fallsBackToChannelChatAndUserOriginIdsAndDropsHiddenUserIds() {
        val channelChat =
            ChatModel(
                id = -100555L,
                title = "Tech News Daily",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.CHANNEL,
                avatarLetters = "TN",
            )
        val flow = createModelFlow(chats = mapOf(-100555L to channelChat))

        val channelModel =
            flow.toMessageModel(
                tdMessage(
                    TdApi.MessageForwardInfo().apply {
                        origin = TdApi.MessageOriginChannel(-100555L, 777L, "")
                    },
                ),
            )
        assertEquals("Tech News Daily", channelModel.forwardedFrom)
        assertEquals(-100555L, channelModel.forwardSourceChatId)
        assertEquals(777L, channelModel.forwardSourceMessageId)
        assertEquals(0L, channelModel.forwardOriginUserId)

        val chatOriginModel =
            flow.toMessageModel(
                tdMessage(
                    TdApi.MessageForwardInfo().apply {
                        origin = TdApi.MessageOriginChat(-100333L, "Group Admin")
                    },
                ),
            )
        assertEquals(-100333L, chatOriginModel.forwardSourceChatId)
        assertEquals(0L, chatOriginModel.forwardSourceMessageId)
        assertEquals(0L, chatOriginModel.forwardOriginUserId)

        val userOriginModel =
            flow.toMessageModel(
                tdMessage(
                    TdApi.MessageForwardInfo().apply {
                        origin = TdApi.MessageOriginUser(99L)
                    },
                ),
            )
        assertEquals(0L, userOriginModel.forwardSourceChatId)
        assertEquals(0L, userOriginModel.forwardSourceMessageId)
        assertEquals(99L, userOriginModel.forwardOriginUserId)

        val hiddenModel =
            flow.toMessageModel(
                tdMessage(
                    TdApi.MessageForwardInfo().apply {
                        origin = TdApi.MessageOriginHiddenUser("Hidden User")
                    },
                ),
            )
        assertEquals("Hidden User", hiddenModel.forwardedFrom)
        assertEquals(0L, hiddenModel.forwardSourceChatId)
        assertEquals(0L, hiddenModel.forwardSourceMessageId)
        assertEquals(0L, hiddenModel.forwardOriginUserId)
    }

    @Test
    fun resolveChatByIdReturnsCachedChatOrFetchesViaGetChatAndReportsErrors() {
        val cachedChat =
            ChatModel(
                id = 100L,
                title = "Cached Chat",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "CC",
            )
        val queries = mutableListOf<TdApi.Function<*>>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val flow =
            ChatResolveFlow(
                scope = scope,
                tdClient = { mock(Client::class.java) },
                authState = MutableStateFlow(AuthState.Ready),
                chats = MutableStateFlow(listOf(cachedChat)),
                sendQuery = { fn ->
                    queries.add(fn)
                    val req = fn as TdApi.GetChat
                    if (req.chatId == 200L) {
                        TdApi.Chat().apply {
                            id = 200L
                            title = "Fetched Channel"
                        }
                    } else {
                        TdApi.Error(400, "Chat not accessible")
                    }
                },
                cacheCreatedChat = { tdChat ->
                    ChatModel(
                        id = tdChat.id,
                        title = tdChat.title,
                        lastMessage = "",
                        time = "",
                        unreadCount = 0,
                        chatType = ChatType.CHANNEL,
                        avatarLetters = "FC",
                    )
                },
            )

        var resolved: ChatModel? = null
        var error: String? = null
        flow.resolveChatById(100L) { c, e ->
            resolved = c
            error = e
        }
        assertEquals(cachedChat, resolved)
        assertNull(error)
        assertTrue(queries.isEmpty())

        flow.resolveChatById(200L) { c, e ->
            resolved = c
            error = e
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(200L, resolved?.id)
        assertEquals("Fetched Channel", resolved?.title)
        assertNull(error)
        assertEquals(1, queries.size)
        assertTrue(queries[0] is TdApi.GetChat)

        flow.resolveChatById(300L) { c, e ->
            resolved = c
            error = e
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(resolved)
        assertEquals("Chat not accessible", error)
    }
}
