package com.teleflip.app.notifications

data class BufferedNotificationMessage(
    val senderKey: String,
    val senderName: String,
    val text: String,
    val timestampMs: Long,
    val isSelf: Boolean = false,
)

data class BufferedChatSummary(
    val chatId: Long,
    val chatTitle: String,
    val messageCount: Int,
    val latestMessage: BufferedNotificationMessage,
)

/**
 * Thread-safe in-memory buffer of recent unread notification messages per chat.
 * Keeps up to [maxMessagesPerChat] messages per chat in chronological order.
 */
class NotificationMessageBuffer(
    private val maxMessagesPerChat: Int = MAX_MESSAGES_PER_CHAT,
) {
    private class ChatEntry(
        var chatTitle: String,
        val messages: ArrayDeque<BufferedNotificationMessage> = ArrayDeque(),
    )

    private val lock = Any()
    private val entries = LinkedHashMap<Long, ChatEntry>()

    fun append(
        chatId: Long,
        chatTitle: String,
        message: BufferedNotificationMessage,
    ): List<BufferedNotificationMessage> =
        synchronized(lock) {
            val entry = entries.getOrPut(chatId) { ChatEntry(chatTitle) }
            if (chatTitle.isNotBlank()) {
                entry.chatTitle = chatTitle
            }
            entry.messages.addLast(message)
            while (entry.messages.size > maxMessagesPerChat) {
                entry.messages.removeFirst()
            }
            entry.messages.toList()
        }

    fun getMessages(chatId: Long): List<BufferedNotificationMessage> =
        synchronized(lock) {
            entries[chatId]?.messages?.toList().orEmpty()
        }

    fun getChatTitle(chatId: Long): String? =
        synchronized(lock) {
            entries[chatId]?.chatTitle
        }

    fun clearChat(chatId: Long) {
        synchronized(lock) {
            entries.remove(chatId)
        }
    }

    fun activeChatIds(): Set<Long> =
        synchronized(lock) {
            entries.keys.toSet()
        }

    fun activeChatCount(): Int =
        synchronized(lock) {
            entries.size
        }

    fun totalMessageCount(): Int =
        synchronized(lock) {
            entries.values.sumOf { it.messages.size }
        }

    fun activeSummaries(): List<BufferedChatSummary> =
        synchronized(lock) {
            entries.mapNotNull { (chatId, entry) ->
                val latest = entry.messages.lastOrNull() ?: return@mapNotNull null
                BufferedChatSummary(
                    chatId = chatId,
                    chatTitle = entry.chatTitle,
                    messageCount = entry.messages.size,
                    latestMessage = latest,
                )
            }
        }

    fun clearAll() {
        synchronized(lock) {
            entries.clear()
        }
    }

    companion object {
        const val MAX_MESSAGES_PER_CHAT = 10
    }
}
