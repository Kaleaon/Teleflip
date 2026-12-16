package com.teleflip.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class NotificationMessageBufferTest {
    @Test
    fun testAppendPreservesChronologicalOrderAndCapsAtTen() {
        val buffer = NotificationMessageBuffer()
        val chatId = 101L

        for (i in 1..13) {
            buffer.append(
                chatId = chatId,
                chatTitle = "Alice",
                message =
                    BufferedNotificationMessage(
                        senderKey = "user:1",
                        senderName = "Alice",
                        text = "Message $i",
                        timestampMs = 1000L * i,
                    ),
            )
        }

        val stored = buffer.getMessages(chatId)
        assertEquals(NotificationMessageBuffer.MAX_MESSAGES_PER_CHAT, stored.size)
        assertEquals("Message 4", stored.first().text)
        assertEquals("Message 13", stored.last().text)
        assertEquals((4..13).map { "Message $it" }, stored.map { it.text })
    }

    @Test
    fun testClearChatRemovesOnlyTargetChat() {
        val buffer = NotificationMessageBuffer()
        buffer.append(1L, "Alice", BufferedNotificationMessage("u1", "Alice", "Hi", 1000L))
        buffer.append(2L, "Bob", BufferedNotificationMessage("u2", "Bob", "Hey", 2000L))

        assertEquals(2, buffer.activeChatCount())
        assertEquals(2, buffer.totalMessageCount())

        buffer.clearChat(1L)

        assertTrue(buffer.getMessages(1L).isEmpty())
        assertNull(buffer.getChatTitle(1L))
        assertEquals(1, buffer.activeChatCount())
        assertEquals(listOf("Hey"), buffer.getMessages(2L).map { it.text })
    }

    @Test
    fun testBufferIsThreadSafeUnderConcurrentAppends() {
        val buffer = NotificationMessageBuffer(maxMessagesPerChat = 10)
        val threads = 8
        val messagesPerThread = 20
        val executor = Executors.newFixedThreadPool(threads)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threads)

        repeat(threads) { threadIndex ->
            executor.submit {
                try {
                    startLatch.await()
                    repeat(messagesPerThread) { msgIndex ->
                        buffer.append(
                            chatId = 999L,
                            chatTitle = "Group",
                            message =
                                BufferedNotificationMessage(
                                    senderKey = "u:$threadIndex",
                                    senderName = "User $threadIndex",
                                    text = "t$threadIndex-m$msgIndex",
                                    timestampMs = (threadIndex * 100 + msgIndex).toLong(),
                                ),
                        )
                    }
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        startLatch.countDown()
        doneLatch.await()
        executor.shutdown()

        assertEquals(10, buffer.getMessages(999L).size)
        assertEquals(1, buffer.activeChatCount())
    }

    @Test
    fun testChatCountIsBoundedEvictingLeastRecentlyAppended() {
        val buffer = NotificationMessageBuffer(maxChats = 3)

        fun msg(text: String) = BufferedNotificationMessage("u", "S", text, 1000L)
        buffer.append(1L, "A", msg("a1"))
        buffer.append(2L, "B", msg("b1"))
        buffer.append(3L, "C", msg("c1"))
        // Re-appending chat 1 makes it most-recent; chat 2 is now eldest.
        buffer.append(1L, "A", msg("a2"))
        buffer.append(4L, "D", msg("d1"))

        assertEquals(3, buffer.activeChatCount())
        assertTrue(buffer.getMessages(2L).isEmpty())
        assertEquals(listOf("a1", "a2"), buffer.getMessages(1L).map { it.text })
        assertEquals(listOf("c1"), buffer.getMessages(3L).map { it.text })
        assertEquals(listOf("d1"), buffer.getMessages(4L).map { it.text })
    }

    @Test
    fun testActiveSummariesPropagateLatestShowPreviewFlag() {
        val buffer = NotificationMessageBuffer()
        buffer.append(
            1L,
            "Alice",
            BufferedNotificationMessage("u1", "Alice", "First", 1000L, showPreview = true),
        )
        buffer.append(
            1L,
            "Alice",
            BufferedNotificationMessage("u1", "Alice", "Second", 2000L, showPreview = false),
        )
        buffer.append(
            2L,
            "Bob",
            BufferedNotificationMessage("u2", "Bob", "Hello", 3000L, showPreview = true),
        )

        val summaries = buffer.activeSummaries().associateBy { it.chatId }
        assertEquals(false, summaries[1L]?.showPreview)
        assertEquals(true, summaries[2L]?.showPreview)
    }
}
