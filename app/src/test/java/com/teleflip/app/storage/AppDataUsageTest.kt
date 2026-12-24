// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class AppDataUsageTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun write(
        parent: File,
        path: String,
        bytes: Int,
    ): File {
        val file = File(parent, path)
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(bytes))
        return file
    }

    @Test
    fun scanBucketsByRootAndEntryNameSortedDescending() {
        val files = temp.newFolder("files")
        write(files, "tdlib_123/db.sqlite", 300)
        write(files, "vosk/model.bin", 200)
        write(files, "update/teleflip.apk", 100)
        write(files, "mystery.bin", 50)
        val external = temp.newFolder("external")
        write(external, "Telegram/photos/a.jpg", 1_000)
        write(external, "Telegram-acct2/videos/b.mp4", 500)
        write(external, "TeleFlip_Exports/chat.txt", 40)
        val cache = temp.newFolder("cache")
        write(cache, "chats.jsonl", 70)
        write(cache, "messages/1.jsonl", 30)
        write(cache, "voice_recordings/note.ogg", 20)

        val summary =
            AppDataUsage.scan(
                listOf(
                    AppDataRoot(files, AppDataRootKind.FILES),
                    AppDataRoot(external, AppDataRootKind.EXTERNAL_FILES),
                    AppDataRoot(cache, AppDataRootKind.CACHE),
                ),
            )

        assertFalse(summary.truncated)
        assertEquals(2_310L, summary.totalBytes)
        assertEquals(10, summary.totalFileCount)
        assertEquals(AppDataBucket.TELEGRAM_MEDIA, summary.buckets[0].bucket)
        assertEquals(1_500L, summary.buckets[0].sizeBytes)
        assertEquals(2, summary.buckets[0].fileCount)
        val byBucket = summary.buckets.associateBy { it.bucket }
        assertEquals(300L, byBucket.getValue(AppDataBucket.TELEGRAM_DATABASE).sizeBytes)
        assertEquals(200L, byBucket.getValue(AppDataBucket.VOICE_MODEL).sizeBytes)
        assertEquals(100L, byBucket.getValue(AppDataBucket.UPDATE_DOWNLOAD).sizeBytes)
        assertEquals(100L, byBucket.getValue(AppDataBucket.CHAT_CACHE).sizeBytes)
        assertEquals(40L, byBucket.getValue(AppDataBucket.EXPORTS).sizeBytes)
        assertEquals(20L, byBucket.getValue(AppDataBucket.TEMP_CACHE).sizeBytes)
        assertEquals(50L, byBucket.getValue(AppDataBucket.OTHER).sizeBytes)
    }

    @Test
    fun scanDedupesNestedAndDuplicateRootsAndHonoursExclusions() {
        val data = temp.newFolder("data")
        write(data, "files/tdlib_1/db", 100)
        write(data, "cache/chats.jsonl", 10)
        write(data, "app_webview/Default/Cookies", 60)
        write(data, "shared_prefs/prefs.xml", 5)

        val summary =
            AppDataUsage.scan(
                listOf(
                    AppDataRoot(File(data, "files"), AppDataRootKind.FILES),
                    AppDataRoot(data, AppDataRootKind.DATA_DIR, excludeTopLevel = setOf("files", "cache")),
                    AppDataRoot(File(data, "files"), AppDataRootKind.FILES),
                ),
            )

        assertEquals(165L, summary.totalBytes)
        val byBucket = summary.buckets.associateBy { it.bucket }
        assertEquals(100L, byBucket.getValue(AppDataBucket.TELEGRAM_DATABASE).sizeBytes)
        assertEquals(60L, byBucket.getValue(AppDataBucket.BROWSER_DATA).sizeBytes)
        assertEquals(5L, byBucket.getValue(AppDataBucket.SETTINGS_DATA).sizeBytes)
        assertFalse(byBucket.containsKey(AppDataBucket.CHAT_CACHE))
    }

    @Test
    fun scanSkipsSymlinksAndMissingRoots() {
        val files = temp.newFolder("files")
        val real = write(files, "tdlib_1/db", 100)
        Files.createSymbolicLink(File(files, "link-to-db").toPath(), real.toPath())

        val summary =
            AppDataUsage.scan(
                listOf(
                    AppDataRoot(files, AppDataRootKind.FILES),
                    AppDataRoot(File(temp.root, "does-not-exist"), AppDataRootKind.CACHE),
                ),
            )

        assertEquals(100L, summary.totalBytes)
        assertEquals(1, summary.totalFileCount)
    }

    @Test
    fun classifyCoversReportAndDownloadNames() {
        assertEquals(
            AppDataBucket.REPORTS,
            AppDataUsage.classify(AppDataRootKind.EXTERNAL_FILES, "teleflip_reports.log"),
        )
        assertEquals(
            AppDataBucket.REPORTS,
            AppDataUsage.classify(AppDataRootKind.FILES, "bug_reports_queue.jsonl"),
        )
        assertEquals(
            AppDataBucket.APP_DOWNLOADS,
            AppDataUsage.classify(AppDataRootKind.EXTERNAL_FILES, "TeleFlip_Downloads"),
        )
        assertEquals(
            AppDataBucket.CHAT_CACHE,
            AppDataUsage.classify(AppDataRootKind.EXTERNAL_CACHE, "chatcache-acct2"),
        )
        assertEquals(
            AppDataBucket.TEMP_CACHE,
            AppDataUsage.classify(AppDataRootKind.DATA_DIR, "code_cache"),
        )
    }

    @Test
    fun formatBytesKeepsOneDecimalSoGigabytesDoNotTruncate() {
        assertEquals("2.7 GB", AppDataUsageFormat.formatBytes(2_867_000_000L))
        assertEquals("312.5 MB", AppDataUsageFormat.formatBytes(312L * 1024 * 1024 + 512 * 1024))
        assertEquals("1.5 KB", AppDataUsageFormat.formatBytes(1536L))
        assertEquals("512 B", AppDataUsageFormat.formatBytes(512L))
        assertEquals("0 B", AppDataUsageFormat.formatBytes(-5L))
        assertTrue(AppDataUsageFormat.formatRow(AppDataBucketUsage(AppDataBucket.OTHER, 2048L, 3)).contains("3 files"))
    }
}
