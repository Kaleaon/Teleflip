// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.SavedMessagesTopicKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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
        flow.applyTopicCountUpdate(TdApi.UpdateSavedMessagesTopicCount(2))

        assertEquals(2, flow.topicCount.value)
        assertEquals(listOf(2L, 1L), flow.topics.value.map { it.topicId })
        assertEquals("Alice", flow.topics.value[0].title)
        assertEquals(SavedMessagesTopicKind.MY_NOTES, flow.topics.value[1].kind)
        assertEquals("My Notes", flow.topics.value[1].title)

        // Removing a topic sets order = 0
        fromAlice.order = 0L
        flow.applyTopicUpdate(TdApi.UpdateSavedMessagesTopic(fromAlice))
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
}
