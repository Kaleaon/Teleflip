// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

/**
 * Bounded, synchronized reverse index mapping a Telegram `userId` to candidate
 * direct `chatId`s alongside [TelegramManager.chatIdToUserId].
 *
 * Follows the [FileReferenceIndex] pattern so [UserCacheFlow.updateUserCache]
 * can resolve candidate direct chats in O(1) instead of scanning `chatMap` and
 * `pendingChats` on every `TdApi.User` update, while keeping memory bounded to
 * [maxEntries] via access-order LRU eviction.
 */
class UserChatIndex(
    private val maxEntries: Int = TelegramManager.USER_SIDE_CACHE_LIMIT,
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val userIdToChatIds = HashMap<Long, MutableSet<Long>>()
    private val chatIdToUserId =
        object : LinkedHashMap<Long, Long>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Long>): Boolean {
                val shouldRemove = size > maxEntries
                if (shouldRemove) {
                    removeUserEntryLocked(eldest.value, eldest.key)
                }
                return shouldRemove
            }
        }

    @Synchronized
    fun index(
        chatId: Long,
        userId: Long,
    ) {
        val previousUserId = chatIdToUserId[chatId]
        if (previousUserId == userId) {
            return
        }
        if (previousUserId != null) {
            removeUserEntryLocked(previousUserId, chatId)
        }
        chatIdToUserId[chatId] = userId
        userIdToChatIds.getOrPut(userId) { LinkedHashSet() }.add(chatId)
    }

    @Synchronized
    fun chatIdsForUser(userId: Long): Set<Long> = userIdToChatIds[userId]?.toSet() ?: emptySet()

    @Synchronized
    fun prune(
        userId: Long,
        chatId: Long,
    ) {
        removeUserEntryLocked(userId, chatId)
        if (chatIdToUserId[chatId] == userId) {
            chatIdToUserId.remove(chatId)
        }
    }

    @Synchronized
    fun clear() {
        userIdToChatIds.clear()
        chatIdToUserId.clear()
    }

    @Synchronized
    fun size(): Int = chatIdToUserId.size

    private fun removeUserEntryLocked(
        userId: Long,
        chatId: Long,
    ) {
        val bucket = userIdToChatIds[userId] ?: return
        bucket.remove(chatId)
        if (bucket.isEmpty()) {
            userIdToChatIds.remove(userId)
        }
    }
}
