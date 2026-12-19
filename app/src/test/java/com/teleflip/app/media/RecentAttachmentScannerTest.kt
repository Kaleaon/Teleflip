// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecentAttachmentScannerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun writeFile(
        dir: File,
        name: String,
        lastModifiedMillis: Long,
    ): File {
        val file = File(dir, name)
        file.writeText("x")
        file.setLastModified(lastModifiedMillis)
        return file
    }

    @Test
    fun returnsTopSevenNewestFilesInDescendingOrder(): Unit =
        runBlocking {
            val root = tempFolder.newFolder("Downloads")
            for (i in 1..12) {
                writeFile(root, "doc_$i.pdf", 1_000_000L + i * 1_000L)
            }

            val result = RecentAttachmentScanner.scanRecentFiles(listOf(root))

            assertEquals(7, result.size)
            assertEquals(
                listOf(
                    "doc_12.pdf",
                    "doc_11.pdf",
                    "doc_10.pdf",
                    "doc_9.pdf",
                    "doc_8.pdf",
                    "doc_7.pdf",
                    "doc_6.pdf",
                ),
                result.map { it.name },
            )
        }

    @Test
    fun enforcesDepthTwoLimitAndSkipsHiddenAndAndroidFolders(): Unit =
        runBlocking {
            val root = tempFolder.newFolder("Storage")
            writeFile(root, "depth1.txt", 3_000L)
            val sub = File(root, "sub").apply { mkdir() }
            writeFile(sub, "depth2.txt", 4_000L)
            val nested = File(sub, "deep").apply { mkdir() }
            writeFile(nested, "depth3.txt", 9_000L)
            val hidden = File(root, ".hidden").apply { mkdir() }
            writeFile(hidden, "secret.txt", 10_000L)
            val androidDir = File(root, "Android").apply { mkdir() }
            writeFile(androidDir, "cache.txt", 11_000L)

            val result = RecentAttachmentScanner.scanRecentFiles(listOf(root))

            assertEquals(listOf("depth2.txt", "depth1.txt"), result.map { it.name })
        }

    @Test
    fun filtersByAllowedExtensionsCaseInsensitively(): Unit =
        runBlocking {
            val root = tempFolder.newFolder("Movies")
            writeFile(root, "clip.MP4", 5_000L)
            writeFile(root, "anim.Gif", 4_000L)
            writeFile(root, "notes.txt", 9_000L)
            writeFile(root, "archive.zip", 8_000L)

            val result =
                RecentAttachmentScanner.scanRecentFiles(
                    roots = listOf(root),
                    allowedExtensions = setOf("mp4", "mkv", "webm", "3gp", "gif"),
                )

            assertEquals(listOf("clip.MP4", "anim.Gif"), result.map { it.name })
        }

    @Test
    fun deduplicatesFilesAcrossRepeatedOrOverlappingRoots(): Unit =
        runBlocking {
            val root = tempFolder.newFolder("Docs")
            val sub = File(root, "nested").apply { mkdir() }
            writeFile(root, "a.pdf", 2_000L)
            writeFile(sub, "b.pdf", 5_000L)

            val result = RecentAttachmentScanner.scanRecentFiles(listOf(root, sub, root))

            assertEquals(listOf("b.pdf", "a.pdf"), result.map { it.name })
        }

    @Test
    fun enforcesMaxVisitedCap(): Unit =
        runBlocking {
            val root = tempFolder.newFolder("BigDir")
            for (i in 1..20) {
                val name = "f_${i.toString().padStart(2, '0')}.txt"
                writeFile(root, name, 1_000L + i * 1_000L)
            }

            val result =
                RecentAttachmentScanner.scanRecentFiles(
                    roots = listOf(root),
                    limit = 7,
                    maxVisited = 5,
                )

            assertEquals(5, result.size)
            assertEquals(
                listOf("f_05.txt", "f_04.txt", "f_03.txt", "f_02.txt", "f_01.txt"),
                result.map { it.name },
            )
        }

    @Test
    fun ignoresNullMissingAndNonDirectoryRoots(): Unit =
        runBlocking {
            val missing = File(tempFolder.root, "does-not-exist")
            val regularFile = writeFile(tempFolder.root, "single.txt", 1_000L)

            val result = RecentAttachmentScanner.scanRecentFiles(listOf(null, missing, regularFile))

            assertTrue(result.isEmpty())
        }

    @Test
    fun respectsPreCancelledCoroutine(): Unit =
        runBlocking {
            val root = tempFolder.newFolder("CancelDir")
            writeFile(root, "a.txt", 1_000L)

            var caughtCancellation = false
            val job =
                launch {
                    cancel()
                    try {
                        RecentAttachmentScanner.scanRecentFiles(listOf(root))
                    } catch (_: CancellationException) {
                        caughtCancellation = true
                    }
                }
            job.join()

            assertTrue(caughtCancellation)
        }
}
