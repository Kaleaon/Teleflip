package com.teleflip.app.model

/**
 * Memory retention bounds for live in-memory chat messages in
 * `TelegramManager._messages` on 512 MB–1 GB Android 8 Go phones
 * (48 MiB Dalvik heap).
 *
 * Startup cache restore already bounds hydrated messages to
 * [MAX_RESIDENT_CHATS] chats and [INACTIVE_CHAT_MESSAGE_LIMIT]
 * messages per chat. This policy extends the same discipline to live
 * ingestion, history pagination, cloud imports, chat close, and
 * `onTrimMemory`:
 * - Inactive (closed) chats retain only the newest
 *   [INACTIVE_CHAT_MESSAGE_LIMIT] messages.
 * - The currently open chat retains up to [ACTIVE_CHAT_MESSAGE_LIMIT]
 *   messages so deep scrollback and jump-to-date/message remain smooth,
 *   and is pinned against LRU chat eviction.
 * - At most [MAX_RESIDENT_CHATS] chats remain resident in `_messages`
 *   simultaneously; least-recently-used non-open chats evict from RAM
 *   while their on-disk `ChatCacheStore` files stay intact.
 * - Under memory pressure (`onTrimMemory`), non-open chats drop at
 *   [TRIM_DROP_INACTIVE_LEVEL] (`TRIM_MEMORY_RUNNING_LOW`), and the
 *   open chat also trims to the inactive tail limit at
 *   [TRIM_OPEN_CHAT_CRITICAL_LEVEL] (`TRIM_MEMORY_RUNNING_CRITICAL`)
 *   or [TRIM_OPEN_CHAT_UI_HIDDEN_LEVEL] (`TRIM_MEMORY_UI_HIDDEN`) and
 *   above.
 */
object LiveMessageRetentionPolicy {
    /** Maximum resident chats kept in `_messages` (matches `RESTORE_MESSAGE_CHAT_LIMIT`). */
    const val MAX_RESIDENT_CHATS: Int = 15

    /** Maximum messages retained per closed/inactive chat (matches `RESTORE_MESSAGE_PER_CHAT_LIMIT`). */
    const val INACTIVE_CHAT_MESSAGE_LIMIT: Int = 50

    /** Maximum messages retained for the currently open chat. */
    const val ACTIVE_CHAT_MESSAGE_LIMIT: Int = 250

    /** `ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW`. */
    const val TRIM_DROP_INACTIVE_LEVEL: Int = 10

    /** `ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL`. */
    const val TRIM_OPEN_CHAT_CRITICAL_LEVEL: Int = 15

    /** `ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN`. */
    const val TRIM_OPEN_CHAT_UI_HIDDEN_LEVEL: Int = 20

    enum class TrimAnchor {
        NEWEST_TAIL,
        OLDEST_HEAD,
    }

    /**
     * Lightweight snapshot fingerprint for `snapshotMessages` change
     * detection. Holds no [MessageModel] references so evicted lists
     * become GC-eligible immediately.
     */
    data class MessageSnapshotFingerprint(
        val count: Int,
        val firstId: Long,
        val lastId: Long,
        val contentDigest: Long,
    )

    fun <T> trimMessages(
        messages: List<T>,
        isActiveChat: Boolean,
        anchor: TrimAnchor = TrimAnchor.NEWEST_TAIL,
        activeLimit: Int = ACTIVE_CHAT_MESSAGE_LIMIT,
        inactiveLimit: Int = INACTIVE_CHAT_MESSAGE_LIMIT,
    ): List<T> {
        val limit = if (isActiveChat) activeLimit else inactiveLimit
        if (limit <= 0) return emptyList()
        if (messages.size <= limit) return messages
        return when (anchor) {
            TrimAnchor.NEWEST_TAIL -> messages.takeLast(limit)
            TrimAnchor.OLDEST_HEAD -> messages.take(limit)
        }
    }

    /**
     * Choose the trim anchor when merging a fetched TDLib history page
     * into an existing sorted message list.
     *
     * When the open chat receives messages strictly older than its
     * current oldest head (upward scroll pagination or jump-to-date /
     * jump-to-message), anchor on [TrimAnchor.OLDEST_HEAD] so trimming
     * drops from the newest end and never discards the newly loaded
     * older page. Otherwise keep [TrimAnchor.NEWEST_TAIL].
     */
    fun anchorForMergedPage(
        existingOldestId: Long?,
        fetchedOldestId: Long?,
        existingNewestId: Long? = null,
        fetchedNewestId: Long? = null,
        isActiveChat: Boolean,
    ): TrimAnchor {
        if (!isActiveChat || existingOldestId == null || fetchedOldestId == null) {
            return TrimAnchor.NEWEST_TAIL
        }
        val loadedOlderThanHead = fetchedOldestId < existingOldestId
        val anchoredAtHeadBelowTail =
            fetchedOldestId == existingOldestId &&
                existingNewestId != null &&
                fetchedNewestId != null &&
                fetchedNewestId < existingNewestId
        return if (loadedOlderThanHead || anchoredAtHeadBelowTail) {
            TrimAnchor.OLDEST_HEAD
        } else {
            TrimAnchor.NEWEST_TAIL
        }
    }

    /**
     * Enforce the resident chat cap [maxResidentChats] using LRU order
     * ([recentChatOrder] ordered oldest-to-newest). [pinnedChatId]
     * (when non-zero) is never evicted.
     */
    fun <T> enforceChatLimit(
        messagesByChat: Map<Long, List<T>>,
        recentChatOrder: Collection<Long>,
        pinnedChatId: Long = 0L,
        maxResidentChats: Int = MAX_RESIDENT_CHATS,
    ): Map<Long, List<T>> {
        val effectiveMax = maxResidentChats.coerceAtLeast(1)
        if (messagesByChat.size <= effectiveMax) return messagesByChat

        val result = LinkedHashMap(messagesByChat)
        val trackedSet = recentChatOrder.toHashSet()

        // Evict untracked non-pinned chats first.
        for (chatId in messagesByChat.keys) {
            if (result.size <= effectiveMax) break
            if (chatId != pinnedChatId && chatId !in trackedSet) {
                result.remove(chatId)
            }
        }

        // Evict tracked chats from least-recently-used to most-recently-used.
        for (chatId in recentChatOrder) {
            if (result.size <= effectiveMax) break
            if (chatId != pinnedChatId) {
                result.remove(chatId)
            }
        }

        return result
    }

    fun shouldDropInactiveChatsOnTrim(level: Int): Boolean = level >= TRIM_DROP_INACTIVE_LEVEL

    fun shouldTrimOpenChatOnTrim(level: Int): Boolean = level >= TRIM_OPEN_CHAT_CRITICAL_LEVEL

    /**
     * Apply system `onTrimMemory(level)` eviction to the resident
     * message map without touching on-disk cache files.
     */
    fun <T> applyTrimMemory(
        messagesByChat: Map<Long, List<T>>,
        openChatId: Long,
        level: Int,
        inactiveLimit: Int = INACTIVE_CHAT_MESSAGE_LIMIT,
    ): Map<Long, List<T>> {
        if (!shouldDropInactiveChatsOnTrim(level)) return messagesByChat
        if (openChatId == 0L) return emptyMap()
        val openMessages = messagesByChat[openChatId] ?: return emptyMap()
        val retained =
            if (shouldTrimOpenChatOnTrim(level)) {
                trimMessages(
                    messages = openMessages,
                    isActiveChat = false,
                    anchor = TrimAnchor.NEWEST_TAIL,
                    inactiveLimit = inactiveLimit,
                )
            } else {
                openMessages
            }
        return mapOf(openChatId to retained)
    }

    fun fingerprintOf(messages: List<MessageModel>): MessageSnapshotFingerprint {
        if (messages.isEmpty()) {
            return MessageSnapshotFingerprint(count = 0, firstId = 0L, lastId = 0L, contentDigest = 0L)
        }
        var digest = -0x340d631b7bdddcdbL
        for (msg in messages) {
            digest = (digest xor msg.id) * 0x100000001b3L
            digest = (digest xor msg.hashCode().toLong()) * 0x100000001b3L
        }
        return MessageSnapshotFingerprint(
            count = messages.size,
            firstId = messages.first().id,
            lastId = messages.last().id,
            contentDigest = digest,
        )
    }
}
