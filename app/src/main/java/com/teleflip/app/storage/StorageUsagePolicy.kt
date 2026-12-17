// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

/**
 * Pure, dependency-free policy for grouping, sorting, and formatting
 * TDLib storage statistics so plain JUnit tests cover the logic without
 * Android or native TDLib dependencies.
 */
enum class StorageMediaCategory(
    val label: String,
    val icon: String,
) {
    PHOTOS("Photos", "🖼"),
    VIDEOS("Videos", "🎬"),
    VOICE("Voice", "🎤"),
    DOCUMENTS("Documents", "📄"),
    STICKERS("Stickers", "🏷"),
    OTHER("Other", "📦"),
}

data class MediaTypeUsage(
    val category: StorageMediaCategory,
    val sizeBytes: Long,
    val fileCount: Int,
)

data class RawChatStorageUsage(
    val chatId: Long,
    val sizeBytes: Long,
    val fileCount: Int,
    val byMediaType: List<MediaTypeUsage>,
)

data class ChatStorageUsage(
    val chatId: Long,
    val title: String,
    val sizeBytes: Long,
    val fileCount: Int,
    val byMediaType: List<MediaTypeUsage>,
)

data class StorageUsageSummary(
    val totalBytes: Long,
    val totalFileCount: Int,
    val byMediaType: List<MediaTypeUsage>,
    val byChat: List<ChatStorageUsage>,
)

object StorageUsagePolicy {
    const val OTHER_SYSTEM_TITLE: String = "Other / System"

    fun resolveChatTitle(
        chatId: Long,
        knownTitle: String?,
    ): String =
        when {
            chatId == 0L -> OTHER_SYSTEM_TITLE
            !knownTitle.isNullOrBlank() -> knownTitle.trim()
            else -> "Chat #$chatId"
        }

    fun aggregateByMediaType(entries: List<MediaTypeUsage>): List<MediaTypeUsage> {
        val grouped = linkedMapOf<StorageMediaCategory, Pair<Long, Int>>()
        entries.forEach { entry ->
            val safeSize = entry.sizeBytes.coerceAtLeast(0L)
            val safeCount = entry.fileCount.coerceAtLeast(0)
            val current = grouped[entry.category]
            grouped[entry.category] =
                if (current == null) {
                    safeSize to safeCount
                } else {
                    (current.first + safeSize) to (current.second + safeCount)
                }
        }
        return grouped.entries
            .map { (category, totals) -> MediaTypeUsage(category, totals.first, totals.second) }
            .filter { it.sizeBytes > 0L }
            .sortedWith(compareByDescending<MediaTypeUsage> { it.sizeBytes }.thenBy { it.category.ordinal })
    }

    fun buildSummary(
        totalBytes: Long,
        totalFileCount: Int,
        rawChats: List<RawChatStorageUsage>,
        titleResolver: (Long) -> String?,
    ): StorageUsageSummary {
        val chats =
            rawChats
                .filter { it.sizeBytes > 0L }
                .map { raw ->
                    ChatStorageUsage(
                        chatId = raw.chatId,
                        title = resolveChatTitle(raw.chatId, titleResolver(raw.chatId)),
                        sizeBytes = raw.sizeBytes.coerceAtLeast(0L),
                        fileCount = raw.fileCount.coerceAtLeast(0),
                        byMediaType = aggregateByMediaType(raw.byMediaType),
                    )
                }
                .sortedWith(compareByDescending<ChatStorageUsage> { it.sizeBytes }.thenBy { it.chatId })

        val allMediaTypes = aggregateByMediaType(rawChats.flatMap { it.byMediaType })

        return StorageUsageSummary(
            totalBytes = totalBytes.coerceAtLeast(0L),
            totalFileCount = totalFileCount.coerceAtLeast(0),
            byMediaType = allMediaTypes,
            byChat = chats,
        )
    }

    fun formatOverviewTitle(totalBytes: Long): String = "📊 Storage Usage (${ChatCacheSizeOptions.formatBytes(totalBytes.coerceAtLeast(0L))})"

    fun formatMediaTypesTitle(totalBytes: Long): String = "🗂 Media Types (${ChatCacheSizeOptions.formatBytes(totalBytes.coerceAtLeast(0L))})"

    fun formatChatTitle(chat: ChatStorageUsage): String {
        val icon = if (chat.chatId == 0L) "⚙" else "💬"
        return "$icon ${chat.title} (${ChatCacheSizeOptions.formatBytes(chat.sizeBytes)})"
    }

    fun formatChatRow(chat: ChatStorageUsage): String {
        val icon = if (chat.chatId == 0L) "⚙" else "💬"
        return "$icon ${chat.title} — ${ChatCacheSizeOptions.formatBytes(chat.sizeBytes)}"
    }

    fun formatMediaTypeRow(usage: MediaTypeUsage): String {
        val size = ChatCacheSizeOptions.formatBytes(usage.sizeBytes)
        return "${usage.category.icon} ${usage.category.label} — $size"
    }

    fun formatFreedMessage(
        scopeLabel: String,
        freedBytes: Long,
    ): String = "Cleared $scopeLabel (${ChatCacheSizeOptions.formatBytes(freedBytes.coerceAtLeast(0L))} freed)"
}
