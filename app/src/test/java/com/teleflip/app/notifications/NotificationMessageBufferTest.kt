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
}
