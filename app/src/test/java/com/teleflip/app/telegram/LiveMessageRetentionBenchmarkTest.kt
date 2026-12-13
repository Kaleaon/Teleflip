package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.ChatCacheStore
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File

/**
 * Before-and-after JVM benchmark comparing retained [MessageModel] count
 * and heap delta across a simulated 50-chat session with 200 messages per
 * chat (10,000 messages total).
 */
class LiveMessageRetentionBenchmarkTest {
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
            File.createTempFile("live-retention-bench", "").apply {
                delete()
                mkdirs()
            }
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun tdMessage(
        chatId: Long,
        id: Long,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            date = (1_700_000_000L + id).toInt()
            isOutgoing = id % 2L == 0L
            content =
                TdApi.MessageText().apply {
                    text = TdApi.FormattedText("Benchmark payload for chat $chatId message $id with realistic body text", emptyArray())
                }
        }

    @Suppress("ExplicitGarbageCollectionCall")
    private fun settledUsedHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        repeat(3) {
            System.gc()
            Thread.sleep(15)
        }
        return rt.totalMemory() - rt.freeMemory()
    }

    @Test
    fun benchmark50ChatsBy200MessagesConfirmsConstantUpperBound() {
        val totalChats = 50
        val messagesPerChat = 200

        // BEFORE (unbounded map): retains all 50 chats and all 10,000 MessageModel instances
        val beforeHeapStart = settledUsedHeapBytes()
        var unbounded: LinkedHashMap<Long, List<MessageModel>>? = LinkedHashMap()
        for (c in 1..totalChats) {
            val chatId = c.toLong()
            unbounded!![chatId] =
                (1L..messagesPerChat.toLong()).map { id ->
                    MessageModel(
                        id = id,
                        chatId = chatId,
                        senderName = "Sender $c",
                        text = "Benchmark payload for chat $chatId message $id with realistic body text",
                        time = "12:00",
                        isOutbound = id % 2L == 0L,
                        status = MessageStatus.READ,
                        mediaType = MediaType.NONE,
                    )
                }
        }
        val unboundedRetainedChats = unbounded!!.size
        val unboundedRetainedMessages = unbounded.values.sumOf { it.size }
        val unboundedHeapDeltaBytes = (settledUsedHeapBytes() - beforeHeapStart).coerceAtLeast(0L)
        // Release unbounded baseline before measuring bounded manager
        unbounded = null

        // AFTER (bounded TelegramManager with LiveMessageRetentionPolicy)
        val manager =
            TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> ChatCacheStore(cacheDir) }).apply {
                setTdClientForTesting(mockClient)
            }
        val afterHeapStart = settledUsedHeapBytes()
        var peakResidentChats = 0
        var peakResidentMessages = 0

        for (c in 1..totalChats) {
            val chatId = c.toLong()
            manager.openChat(chatId)
            val batch = (messagesPerChat.toLong() downTo 1L).map { id -> tdMessage(chatId, id) }.toTypedArray()
            manager.handleMessagesListForTesting(batch)
            peakResidentChats = maxOf(peakResidentChats, manager.messages.value.size)
            peakResidentMessages = maxOf(peakResidentMessages, manager.messages.value.values.sumOf { it.size })
            manager.closeChat(chatId)
        }
        val boundedRetainedChats = manager.messages.value.size
        val boundedRetainedMessages = manager.messages.value.values.sumOf { it.size }
        val boundedHeapDeltaBytes = (settledUsedHeapBytes() - afterHeapStart).coerceAtLeast(0L)

        val expectedClosedMax =
            LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS * LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT
        val expectedPeakMax =
            LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT +
                (LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS - 1) * LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT

        println(
            "LiveMessageRetentionBenchmark: " +
                "BEFORE chats=$unboundedRetainedChats msgs=$unboundedRetainedMessages heapDelta=${unboundedHeapDeltaBytes / 1024}KB | " +
                "AFTER chats=$boundedRetainedChats msgs=$boundedRetainedMessages " +
                "peakChats=$peakResidentChats peakMsgs=$peakResidentMessages heapDelta=${boundedHeapDeltaBytes / 1024}KB",
        )

        assertEquals(totalChats, unboundedRetainedChats)
        assertEquals(totalChats * messagesPerChat, unboundedRetainedMessages)

        assertEquals(LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS, boundedRetainedChats)
        assertEquals(expectedClosedMax, boundedRetainedMessages)
        assertTrue("Peak resident chats must stay <= 15", peakResidentChats <= LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS)
        assertTrue("Peak resident messages must stay <= $expectedPeakMax", peakResidentMessages <= expectedPeakMax)
        assertTrue(
            "Bounded retained messages ($boundedRetainedMessages) must be less than 10% of unbounded ($unboundedRetainedMessages)",
            boundedRetainedMessages * 10 < unboundedRetainedMessages,
        )
    }
}
