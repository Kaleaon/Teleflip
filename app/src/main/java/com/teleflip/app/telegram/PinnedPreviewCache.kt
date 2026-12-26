package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.PinnedMessagePreview

/**
 * Thread-safe LRU-bounded per-chat cache of pinned message previews.
 * Bounded across chats and within each chat to prevent unbounded heap growth.
 */
class PinnedPreviewCache(
    maxChats: Int = DEFAULT_MAX_CHATS,
    private val maxPreviewsPerChat: Int = DEFAULT_MAX_PREVIEWS_PER_CHAT,
) {
    private val cache = BoundedCache<Long, BoundedCache<Long, PinnedMessagePreview>>(maxChats)

    @Synchronized
    fun put(
        chatId: Long,
        preview: PinnedMessagePreview,
    ) {
        val perChat =
            cache[chatId] ?: BoundedCache<Long, PinnedMessagePreview>(maxPreviewsPerChat).also {
                cache[chatId] = it
            }
        perChat[preview.messageId] = preview
    }

    @Synchronized
    fun putAll(
        chatId: Long,
        previews: Collection<PinnedMessagePreview>,
    ) {
        if (previews.isEmpty()) return
        val perChat =
            cache[chatId] ?: BoundedCache<Long, PinnedMessagePreview>(maxPreviewsPerChat).also {
                cache[chatId] = it
            }
        previews.forEach { preview ->
            perChat[preview.messageId] = preview
        }
    }

    @Synchronized
    fun get(
        chatId: Long,
        messageId: Long,
    ): PinnedMessagePreview? = cache[chatId]?.get(messageId)

    @Synchronized
    fun getAllForChat(chatId: Long): Map<Long, PinnedMessagePreview> {
        val perChat = cache[chatId] ?: return emptyMap()
        return perChat.snapshot()
    }

    @Synchronized
    fun remove(
        chatId: Long,
        messageId: Long,
    ) {
        cache[chatId]?.remove(messageId)
    }

    @Synchronized
    fun clearChat(chatId: Long) {
        cache.remove(chatId)
    }

    @Synchronized
    fun restoreChat(
        chatId: Long,
        previews: Map<Long, PinnedMessagePreview>,
    ) {
        if (previews.isEmpty()) {
            cache.remove(chatId)
            return
        }
        val restored = BoundedCache<Long, PinnedMessagePreview>(maxPreviewsPerChat)
        previews.forEach { (id, preview) -> restored[id] = preview }
        cache[chatId] = restored
    }

    @Synchronized
    fun clearAll() {
        cache.clear()
    }

    companion object {
        const val DEFAULT_MAX_CHATS = 64
        const val DEFAULT_MAX_PREVIEWS_PER_CHAT = 100
    }
}
