package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheStore
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.`when`
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class LiveMessageRetentionUpdateTest {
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
            File.createTempFile("live-retention-test", "").apply {
                delete()
                mkdirs()
            }
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
        cacheDir.deleteRecursively()
    }

    private fun newManager(): TelegramManager =
        TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> ChatCacheStore(cacheDir) }).apply {
            setTdClientForTesting(mockClient)
        }

    private fun tdMessage(
        chatId: Long,
        id: Long,
        text: String = "msg-$id",
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            date = (1_700_000_000L + id).toInt()
            isOutgoing = false
            content =
                TdApi.MessageText().apply {
                    this.text = TdApi.FormattedText(text, emptyArray())
                }
        }

    private fun modelMessage(
        chatId: Long,
        id: Long,
        text: String = "msg-$id",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = text,
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.NONE,
        )

    private fun anyMessageSequence(): Sequence<CachedMessage> {
        any<Sequence<CachedMessage>>()
        return emptySequence()
    }

    private fun anyMessageModelIterable(): Iterable<MessageModel> {
        any<Iterable<MessageModel>>()
        return emptyList()
    }

    private fun tdPoll(
        pollId: Long,
        questionText: String,
        totalVoterCount: Int = 1,
        isClosed: Boolean = false,
    ): TdApi.Poll =
        TdApi.Poll().apply {
            id = pollId
            question = TdApi.FormattedText(questionText, emptyArray())
            options =
                arrayOf(
                    TdApi.PollOption().apply {
                        text = TdApi.FormattedText("Yes", emptyArray())
                        voterCount = totalVoterCount
                        votePercentage = 100
                    },
                    TdApi.PollOption().apply {
                        text = TdApi.FormattedText("No", emptyArray())
                        voterCount = 0
                        votePercentage = 0
                    },
                )
            this.totalVoterCount = totalVoterCount
            this.isClosed = isClosed
            isAnonymous = true
            type = TdApi.PollTypeRegular()
        }

    private fun tdPollMessage(
        chatId: Long,
        messageId: Long,
        poll: TdApi.Poll,
    ): TdApi.Message =
        TdApi.Message().apply {
            id = messageId
            this.chatId = chatId
            date = (1_700_000_000L + messageId).toInt()
            isOutgoing = false
            content = TdApi.MessagePoll().apply { this.poll = poll }
        }

    @Test
    fun backgroundPinDeleteEditAndPollForClosedChatsDoNotInsertIntoMessagesOrWipeDiskCache() {
        val store = ChatCacheStore(cacheDir)
        val manager = newManager()

        val closedDiskByChat =
            (201L..204L).associateWith { chatId ->
                (1L..3L).map { id -> modelMessage(chatId, id, "cached-$chatId-$id") }
            }
        closedDiskByChat.forEach { (chatId, msgs) ->
            store.saveMessages(chatId, msgs.map { CachedMessage.fromModel(it) })
        }

        val closedPinChat = ChatModel(201L, "Closed Pin Chat", "cached-201-3", "10:00", 0, ChatType.GROUP, "CP")
        manager.setChatsForTesting(listOf(closedPinChat))
        manager.setMessagesForTesting(mapOf(1L to listOf(modelMessage(1L, 10L, "resident"))))
        manager.snapshotMessagesForTesting()

        val beforeMap = manager.messages.value

        manager.onResult(
            TdApi.UpdateMessageIsPinned().apply {
                chatId = 201L
                messageId = 2L
                isPinned = true
            },
        )
        manager.onResult(
            TdApi.UpdateDeleteMessages().apply {
                chatId = 202L
                messageIds = longArrayOf(1L, 2L)
                isPermanent = true
                fromCache = false
            },
        )
        manager.onResult(
            TdApi.UpdateMessageEdited().apply {
                chatId = 203L
                messageId = 1L
                editDate = 1_700_000_200
                replyMarkup = TdApi.ReplyMarkupInlineKeyboard()
            },
        )
        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = 9001L, questionText = "Closed chat poll")))

        assertSame("Non-resident updates must preserve _messages map identity", beforeMap, manager.messages.value)
        assertEquals(setOf(1L), manager.messages.value.keys)
        assertEquals(
            "UpdateMessageIsPinned must still mirror pinned IDs into chatMap for closed chats",
            listOf(2L),
            manager.chatMap[201L]?.getEffectivePinnedMessageIds(),
        )

        manager.snapshotMessagesForTesting()
        closedDiskByChat.forEach { (chatId, expected) ->
            assertEquals(
                "Disk cache for closed chat $chatId must stay intact",
                expected,
                store.loadMessages(chatId).map { it.toModel() },
            )
        }
    }

    @Test
    fun nonMatchingUpdatePollPreservesMapIdentityAndMatchingUpdatePollCopiesOnlyMatchingChats() {
        val saveCalls = AtomicInteger(0)
        val storeSpy = spy(ChatCacheStore(cacheDir))
        doAnswer { invocation ->
            saveCalls.incrementAndGet()
            invocation.callRealMethod()
        }.`when`(storeSpy).saveMessages(anyLong(), anyMessageSequence())
        doAnswer { invocation ->
            saveCalls.incrementAndGet()
            invocation.callRealMethod()
        }.`when`(storeSpy).saveMessageModels(anyLong(), anyMessageModelIterable())

        val manager =
            TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> storeSpy }).apply {
                setTdClientForTesting(mockClient)
            }

        val initialPoll = tdPoll(pollId = 500L, questionText = "Initial question", totalVoterCount = 1)
        manager.handleIncomingMessageForTesting(tdPollMessage(chatId = 1L, messageId = 11L, poll = initialPoll))
        manager.handleIncomingMessageForTesting(tdPollMessage(chatId = 2L, messageId = 22L, poll = initialPoll))
        manager.handleIncomingMessageForTesting(tdMessage(chatId = 3L, id = 33L, text = "plain-chat"))
        manager.snapshotMessagesForTesting()
        saveCalls.set(0)

        val beforeMap = manager.messages.value
        val chat1Before = beforeMap.getValue(1L)
        val chat2Before = beforeMap.getValue(2L)
        val chat3Before = beforeMap.getValue(3L)

        // Non-matching poll update must preserve map identity, copy zero lists, and trigger zero disk writes
        manager.onResult(TdApi.UpdatePoll(tdPoll(pollId = 999L, questionText = "Unrelated poll", totalVoterCount = 9)))
        assertSame(beforeMap, manager.messages.value)
        assertSame(chat1Before, manager.messages.value.getValue(1L))
        assertSame(chat2Before, manager.messages.value.getValue(2L))
        assertSame(chat3Before, manager.messages.value.getValue(3L))
        manager.snapshotMessagesForTesting()
        assertEquals(0, saveCalls.get())

        // Matching poll update updates every matching resident chat while keeping unrelated chat list reference
        manager.onResult(
            TdApi.UpdatePoll(
                tdPoll(pollId = 500L, questionText = "Updated question", totalVoterCount = 42, isClosed = true),
            ),
        )
        assertEquals("Updated question", manager.messages.value.getValue(1L).single().pollQuestion)
        assertEquals(42, manager.messages.value.getValue(1L).single().pollTotalVoters)
        assertTrue(manager.messages.value.getValue(1L).single().pollIsClosed)
        assertEquals("Updated question", manager.messages.value.getValue(2L).single().pollQuestion)
        assertEquals(42, manager.messages.value.getValue(2L).single().pollTotalVoters)
        assertTrue(manager.messages.value.getValue(2L).single().pollIsClosed)
        assertSame(
            "Unrelated resident chat list must not be copied",
            chat3Before,
            manager.messages.value.getValue(3L),
        )
    }

    @Test
    fun snapshotMessagesSkipsUninitializedEmptyListButPersistsResidentPermanentDeletion() {
        val store = ChatCacheStore(cacheDir)
        val manager = newManager()

        // Uninitialized empty list in _messages must NOT overwrite an existing disk cache
        val uninitializedDisk = (1L..5L).map { id -> modelMessage(301L, id, "keep-$id") }
        store.saveMessages(301L, uninitializedDisk.map { CachedMessage.fromModel(it) })
        manager.setMessagesForTesting(mapOf(301L to emptyList()))
        manager.snapshotMessagesForTesting()
        assertEquals(uninitializedDisk, store.loadMessages(301L).map { it.toModel() })

        // Resident chat with prior saved fingerprint MUST persist empty list when all messages are deleted
        val residentMsgs = listOf(modelMessage(302L, 1L, "first"), modelMessage(302L, 2L, "second"))
        manager.setMessagesForTesting(mapOf(302L to residentMsgs))
        manager.snapshotMessagesForTesting()
        assertEquals(residentMsgs, store.loadMessages(302L).map { it.toModel() })

        manager.onResult(
            TdApi.UpdateDeleteMessages().apply {
                chatId = 302L
                messageIds = longArrayOf(1L, 2L)
                isPermanent = true
                fromCache = false
            },
        )
        assertEquals(emptyList<MessageModel>(), manager.messages.value[302L])

        manager.snapshotMessagesForTesting()
        assertEquals(emptyList<MessageModel>(), store.loadMessages(302L).map { it.toModel() })
    }

    @Test
    fun burstOf50ClosedChatUpdatesPreservesSizeMapIdentityAndZeroSaveWrites() {
        val saveCalls = AtomicInteger(0)
        val storeSpy = spy(ChatCacheStore(cacheDir))
        doAnswer { invocation ->
            saveCalls.incrementAndGet()
            invocation.callRealMethod()
        }.`when`(storeSpy).saveMessages(anyLong(), anyMessageSequence())
        doAnswer { invocation ->
            saveCalls.incrementAndGet()
            invocation.callRealMethod()
        }.`when`(storeSpy).saveMessageModels(anyLong(), anyMessageModelIterable())

        val manager =
            TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> storeSpy }).apply {
                setTdClientForTesting(mockClient)
            }

        // Seed 50 closed chats on disk and 2 resident chats in memory
        for (chatId in 1001L..1050L) {
            storeSpy.saveMessages(
                chatId,
                listOf(CachedMessage.fromModel(modelMessage(chatId, 1L, "disk-$chatId"))),
            )
        }
        manager.setMessagesForTesting(
            mapOf(
                1L to listOf(modelMessage(1L, 10L, "resident-1")),
                2L to listOf(modelMessage(2L, 20L, "resident-2")),
            ),
        )
        manager.snapshotMessagesForTesting()
        saveCalls.set(0)

        val beforeSize = manager.messages.value.size
        val beforeMap = manager.messages.value

        for (i in 0 until 50) {
            val closedChatId = 1001L + i
            when (i % 4) {
                0 -> {
                    manager.onResult(
                        TdApi.UpdateMessageIsPinned().apply {
                            chatId = closedChatId
                            messageId = 1L
                            isPinned = true
                        },
                    )
                }
                1 -> {
                    manager.onResult(
                        TdApi.UpdateDeleteMessages().apply {
                            chatId = closedChatId
                            messageIds = longArrayOf(1L)
                            isPermanent = true
                            fromCache = false
                        },
                    )
                }
                2 -> {
                    manager.onResult(
                        TdApi.UpdateMessageEdited().apply {
                            chatId = closedChatId
                            messageId = 1L
                            editDate = 1_700_000_500 + i
                            replyMarkup = TdApi.ReplyMarkupInlineKeyboard()
                        },
                    )
                }
                else -> {
                    manager.onResult(
                        TdApi.UpdatePoll(tdPoll(pollId = 50_000L + i, questionText = "Closed poll $i")),
                    )
                }
            }
        }

        manager.snapshotMessagesForTesting()

        assertEquals(beforeSize, manager.messages.value.size)
        assertSame(beforeMap, manager.messages.value)
        assertEquals(0, saveCalls.get())
        assertEquals(1, storeSpy.loadMessages(1001L).size)
        assertEquals(1, storeSpy.loadMessages(1050L).size)
    }
}
