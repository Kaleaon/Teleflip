// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageUsagePolicyTest {
    @Test
    fun resolveChatTitleHandlesSystemKnownAndUnknownChats() {
        assertEquals("Other / System", StorageUsagePolicy.resolveChatTitle(0L, null))
        assertEquals("Other / System", StorageUsagePolicy.resolveChatTitle(0L, "Ignored"))
        assertEquals("Family Group", StorageUsagePolicy.resolveChatTitle(42L, "  Family Group  "))
        assertEquals("Chat #99", StorageUsagePolicy.resolveChatTitle(99L, null))
        assertEquals("Chat #-100123", StorageUsagePolicy.resolveChatTitle(-100123L, "   "))
    }

    @Test
    fun aggregateByMediaTypeSumsDuplicatesFiltersZeroAndSortsDescending() {
        val entries =
            listOf(
                MediaTypeUsage(StorageMediaCategory.PHOTOS, 2L * ChatCacheSizeOptions.MB, 4),
                MediaTypeUsage(StorageMediaCategory.VIDEOS, 10L * ChatCacheSizeOptions.MB, 2),
                MediaTypeUsage(StorageMediaCategory.PHOTOS, 3L * ChatCacheSizeOptions.MB, 6),
                MediaTypeUsage(StorageMediaCategory.STICKERS, 0L, 0),
                MediaTypeUsage(StorageMediaCategory.DOCUMENTS, 512L * 1024L, 1),
            )

        val result = StorageUsagePolicy.aggregateByMediaType(entries)

        assertEquals(3, result.size)
        assertEquals(StorageMediaCategory.VIDEOS, result[0].category)
        assertEquals(10L * ChatCacheSizeOptions.MB, result[0].sizeBytes)
        assertEquals(2, result[0].fileCount)

        assertEquals(StorageMediaCategory.PHOTOS, result[1].category)
        assertEquals(5L * ChatCacheSizeOptions.MB, result[1].sizeBytes)
        assertEquals(10, result[1].fileCount)

        assertEquals(StorageMediaCategory.DOCUMENTS, result[2].category)
        assertEquals(512L * 1024L, result[2].sizeBytes)
    }

    @Test
    fun buildSummarySortsChatsDescendingResolvesTitlesAndAggregatesMediaTypes() {
        val rawChats =
            listOf(
                RawChatStorageUsage(
                    chatId = 10L,
                    sizeBytes = 5L * ChatCacheSizeOptions.MB,
                    fileCount = 3,
                    byMediaType =
                        listOf(
                            MediaTypeUsage(StorageMediaCategory.PHOTOS, 5L * ChatCacheSizeOptions.MB, 3),
                        ),
                ),
                RawChatStorageUsage(
                    chatId = 0L,
                    sizeBytes = 2L * ChatCacheSizeOptions.MB,
                    fileCount = 8,
                    byMediaType =
                        listOf(
                            MediaTypeUsage(StorageMediaCategory.STICKERS, 2L * ChatCacheSizeOptions.MB, 8),
                        ),
                ),
                RawChatStorageUsage(
                    chatId = 20L,
                    sizeBytes = 50L * ChatCacheSizeOptions.MB,
                    fileCount = 12,
                    byMediaType =
                        listOf(
                            MediaTypeUsage(StorageMediaCategory.VIDEOS, 40L * ChatCacheSizeOptions.MB, 4),
                            MediaTypeUsage(StorageMediaCategory.PHOTOS, 10L * ChatCacheSizeOptions.MB, 8),
                        ),
                ),
                RawChatStorageUsage(
                    chatId = 30L,
                    sizeBytes = 0L,
                    fileCount = 0,
                    byMediaType = emptyList(),
                ),
            )

        val titles = mapOf(20L to "Heavy Group")
        val summary =
            StorageUsagePolicy.buildSummary(
                totalBytes = 57L * ChatCacheSizeOptions.MB,
                totalFileCount = 23,
                rawChats = rawChats,
                titleResolver = { titles[it] },
            )

        assertEquals(57L * ChatCacheSizeOptions.MB, summary.totalBytes)
        assertEquals(23, summary.totalFileCount)
        assertEquals(3, summary.byChat.size)

        assertEquals(20L, summary.byChat[0].chatId)
        assertEquals("Heavy Group", summary.byChat[0].title)
        assertEquals(10L, summary.byChat[1].chatId)
        assertEquals("Chat #10", summary.byChat[1].title)
        assertEquals(0L, summary.byChat[2].chatId)
        assertEquals("Other / System", summary.byChat[2].title)

        assertEquals(3, summary.byMediaType.size)
        assertEquals(StorageMediaCategory.VIDEOS, summary.byMediaType[0].category)
        assertEquals(40L * ChatCacheSizeOptions.MB, summary.byMediaType[0].sizeBytes)
        assertEquals(StorageMediaCategory.PHOTOS, summary.byMediaType[1].category)
        assertEquals(15L * ChatCacheSizeOptions.MB, summary.byMediaType[1].sizeBytes)
        assertEquals(StorageMediaCategory.STICKERS, summary.byMediaType[2].category)
        assertEquals(2L * ChatCacheSizeOptions.MB, summary.byMediaType[2].sizeBytes)
    }

    @Test
    fun formatHelpersUseChatCacheSizeOptionsByteUnits() {
        val chat =
            ChatStorageUsage(
                chatId = 1L,
                title = "Alice",
                sizeBytes = 12L * ChatCacheSizeOptions.MB,
                fileCount = 5,
                byMediaType = emptyList(),
            )
        val systemChat =
            ChatStorageUsage(
                chatId = 0L,
                title = StorageUsagePolicy.OTHER_SYSTEM_TITLE,
                sizeBytes = 512L * 1024L,
                fileCount = 2,
                byMediaType = emptyList(),
            )
        val media = MediaTypeUsage(StorageMediaCategory.VIDEOS, 2L * ChatCacheSizeOptions.GB, 4)

        assertEquals("📊 Storage Usage (12 MB)", StorageUsagePolicy.formatOverviewTitle(12L * ChatCacheSizeOptions.MB))
        assertEquals("🗂 Media Types (2 GB)", StorageUsagePolicy.formatMediaTypesTitle(2L * ChatCacheSizeOptions.GB))
        assertEquals("💬 Alice — 12 MB", StorageUsagePolicy.formatChatRow(chat))
        assertEquals("⚙ Other / System — 512 KB", StorageUsagePolicy.formatChatRow(systemChat))
        assertEquals("🎬 Videos — 2 GB", StorageUsagePolicy.formatMediaTypeRow(media))
        assertEquals("Cleared Videos in Alice (12 MB freed)", StorageUsagePolicy.formatFreedMessage("Videos in Alice", 12L * ChatCacheSizeOptions.MB))
        assertTrue(StorageUsagePolicy.formatChatTitle(chat).contains("Alice (12 MB)"))
    }
}
