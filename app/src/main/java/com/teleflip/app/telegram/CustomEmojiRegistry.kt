package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.StickerItem

/**
 * Process-wide custom-emoji sticker registry, extracted
 * verbatim from TelegramManager's companion (CODE-01 slice
 * 138). TelegramManager keeps delegating companion stubs;
 * the cache limit const stays on TelegramManager.
 */
object CustomEmojiRegistry {
    private val DEFAULT_CUSTOM_EMOJIS =
        mapOf(
            "custom_emoji_1001" to StickerItem(fileId = 1001, emoji = "⭐", filePath = null, setName = "Custom Emoji 1001"),
            "custom_emoji_1002" to StickerItem(fileId = 1002, emoji = "🚀", filePath = null, setName = "Custom Emoji 1002"),
            "custom_emoji_1003" to StickerItem(fileId = 1003, emoji = "💎", filePath = null, setName = "Custom Emoji 1003"),
            "custom_emoji_1004" to StickerItem(fileId = 1004, emoji = "⚡", filePath = null, setName = "Custom Emoji 1004"),
            "custom_emoji_1005" to StickerItem(fileId = 1005, emoji = "🎉", filePath = null, setName = "Custom Emoji 1005"),
        )

    private val fileIdIndexLock = Any()
    private val fileIdToKeys = HashMap<Int, MutableSet<String>>()

    // Heap slice 6: was an unbounded static ConcurrentHashMap;
    // every registered custom emoji stayed resident for the
    // process life. Defaults fall back via DEFAULT_CUSTOM_EMOJIS
    // on read so they do not consume cache slots; a registered
    // sticker evicted under pressure simply re-registers on its
    // next use.
    val cache =
        BoundedCache<String, StickerItem>(
            maxEntries = TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT,
            onEvict = { key, item ->
                if (item.fileId > 0) {
                    synchronized(fileIdIndexLock) {
                        removeIndexEntryLocked(item.fileId, key)
                    }
                }
            },
        )

    private fun removeIndexEntryLocked(
        fileId: Int,
        key: String,
    ) {
        val bucket = fileIdToKeys[fileId] ?: return
        bucket.remove(key)
        if (bucket.isEmpty()) {
            fileIdToKeys.remove(fileId)
        }
    }

    fun registerCustomEmojiSticker(
        key: String,
        item: StickerItem,
    ) {
        val previous = cache[key]
        cache[key] = item
        synchronized(fileIdIndexLock) {
            if (previous != null && previous.fileId > 0 && previous.fileId != item.fileId) {
                removeIndexEntryLocked(previous.fileId, key)
            }
            if (item.fileId > 0) {
                fileIdToKeys.getOrPut(item.fileId) { LinkedHashSet() }.add(key)
            }
        }
    }

    fun updateFilePath(
        fileId: Int,
        path: String?,
    ) {
        if (fileId <= 0) return
        val keys =
            synchronized(fileIdIndexLock) {
                fileIdToKeys[fileId]?.toList() ?: return
            }
        var staleKeys: MutableList<String>? = null
        for (key in keys) {
            val updated =
                cache.updateIfPresent(key) { item ->
                    if (item.fileId == fileId && item.filePath != path) {
                        item.copy(filePath = path)
                    } else {
                        item
                    }
                }
            if (updated == null || updated.fileId != fileId) {
                if (staleKeys == null) staleKeys = mutableListOf()
                staleKeys.add(key)
            }
        }
        if (staleKeys != null) {
            synchronized(fileIdIndexLock) {
                for (key in staleKeys) {
                    removeIndexEntryLocked(fileId, key)
                }
            }
        }
    }

    fun clear() {
        cache.clear()
        synchronized(fileIdIndexLock) {
            fileIdToKeys.clear()
        }
    }

    fun getCustomEmojiSticker(key: String): StickerItem? = cache[key] ?: DEFAULT_CUSTOM_EMOJIS[key]

    fun getCustomEmojiFilePath(key: String): String? {
        val item = getCustomEmojiSticker(key) ?: return null
        return item.filePath?.ifBlank { null }
    }
}
