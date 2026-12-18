package com.teleflip.app.ui

/**
 * Bounded per-conversation jump-back stack storing prior reading-position
 * message IDs before quote or pinned-banner jumps.
 */
class ConversationJumpBackStack(
    private val maxEntriesPerChat: Int = MAX_ENTRIES_PER_CHAT,
) {
    private val stacks: MutableMap<Long, ArrayDeque<Long>> = mutableMapOf()

    fun push(
        chatId: Long,
        anchorMessageId: Long?,
        targetMessageId: Long,
    ): Boolean {
        if (anchorMessageId == null || anchorMessageId <= 0L || anchorMessageId == targetMessageId) {
            return false
        }
        val stack = stacks.getOrPut(chatId) { ArrayDeque() }
        if (stack.lastOrNull() == anchorMessageId) {
            return false
        }
        if (stack.size >= maxEntriesPerChat) {
            stack.removeFirst()
        }
        stack.addLast(anchorMessageId)
        return true
    }

    fun pop(chatId: Long): Long? {
        val stack = stacks[chatId] ?: return null
        val popped = stack.removeLastOrNull()
        if (stack.isEmpty()) {
            stacks.remove(chatId)
        }
        return popped
    }

    fun rollback(
        chatId: Long,
        anchorMessageId: Long,
    ): Boolean {
        val stack = stacks[chatId] ?: return false
        if (stack.lastOrNull() != anchorMessageId) return false
        stack.removeLast()
        if (stack.isEmpty()) {
            stacks.remove(chatId)
        }
        return true
    }

    fun hasEntries(chatId: Long?): Boolean = chatId != null && !stacks[chatId].isNullOrEmpty()

    fun size(chatId: Long): Int = stacks[chatId]?.size ?: 0

    fun clearChat(chatId: Long?) {
        if (chatId != null) {
            stacks.remove(chatId)
        }
    }

    companion object {
        const val MAX_ENTRIES_PER_CHAT = 20
    }
}
