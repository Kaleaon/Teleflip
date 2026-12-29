// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SdPublicDownloadsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var originalDetector: (Context) -> File?

    @Before
    fun setUp() {
        originalDetector = StorageManager.sdCardDetector
        StorageManager.invalidateCache()
        StorageManager.timeProvider = System::currentTimeMillis
    }

    @After
    fun tearDown() {
        StorageManager.sdCardDetector = originalDetector
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
    }

    @Test
    fun acceptsOnlySelectedVolumePublicDownloads() {
        assertTrue(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "ABCD-1234:Download"))
        assertTrue(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "abcd-1234:Downloads"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "primary:Download"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "EFGH-5678:Download"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "ABCD-1234:"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "ABCD-1234:Download/TeleFlip"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("primary", "primary:Download"))
    }

    @Test
    fun rawWritesNeverOverwriteAndDeduplicateOnlyExactContents() {
        val dir = temp.newFolder("Download")
        val original = File(dir, "photo.jpg").apply { writeText("abc") }
        val saved = SdPublicDownloads.saveRaw(dir, "photo.jpg", 3) { "xyz".byteInputStream() }
        assertEquals("abc", original.readText())
        assertEquals("photo (1).jpg", saved.displayName)
        assertEquals("xyz", saved.file?.readText())
        val again = SdPublicDownloads.saveRaw(dir, "photo.jpg", 3) { "xyz".byteInputStream() }
        assertEquals(saved, again)
        assertEquals(2, dir.listFiles()?.size)
    }

    @Test
    fun rawRejectsPathTraversal() {
        val dir = temp.newFolder("Download")
        assertTrue(runCatching { SdPublicDownloads.saveRaw(dir, "../outside.txt", 3) { "bad".byteInputStream() } }.isFailure)
        assertFalse(File(dir.parentFile, "outside.txt").exists())
    }

    @Test
    fun rawRejectsBlankAndSpecialNames() {
        val dir = temp.newFolder("Download")
        for (invalid in listOf("", "   ", ".", "..", "a/b.txt", "a\\b.txt")) {
            assertTrue("Expected failure for '$invalid'", runCatching { SdPublicDownloads.saveRaw(dir, invalid, 3) { "bad".byteInputStream() } }.isFailure)
        }
        assertEquals(0, dir.listFiles()?.size)
    }

    @Test
    fun incompleteCopyDeletesOnlyItsNewPartialFile() {
        val dir = temp.newFolder("Download")
        val original = File(dir, "photo.jpg").apply { writeText("keep") }
        val attempt = runCatching { SdPublicDownloads.saveRaw(dir, "photo.jpg", 5) { "bad".byteInputStream() } }
        assertTrue(attempt.isFailure)
        assertEquals("keep", original.readText())
        assertFalse(File(dir, "photo (1).jpg").exists())
    }

    @Test
    fun concurrentSavesWithDifferentFilenamesExecuteInParallel() {
        val dir = temp.newFolder("Download")
        val bothEnteredCopy = CountDownLatch(2)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first =
                executor.submit<SdPublicDownloads.Saved> {
                    SdPublicDownloads.saveRaw(dir, "alpha.txt", 5) {
                        bothEnteredCopy.countDown()
                        assertTrue("Expected parallel execution without singleton lock", bothEnteredCopy.await(5, TimeUnit.SECONDS))
                        "alpha".byteInputStream()
                    }
                }
            val second =
                executor.submit<SdPublicDownloads.Saved> {
                    SdPublicDownloads.saveRaw(dir, "beta.txt", 4) {
                        bothEnteredCopy.countDown()
                        assertTrue("Expected parallel execution without singleton lock", bothEnteredCopy.await(5, TimeUnit.SECONDS))
                        "beta".byteInputStream()
                    }
                }
            assertEquals("alpha.txt", first.get(5, TimeUnit.SECONDS).displayName)
            assertEquals("beta.txt", second.get(5, TimeUnit.SECONDS).displayName)
            assertEquals("alpha", File(dir, "alpha.txt").readText())
            assertEquals("beta", File(dir, "beta.txt").readText())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun concurrentSavesWithSameFilenameSerializeAvoidOverwriteAndDeduplicate() {
        val dir = temp.newFolder("Download")
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first =
                executor.submit<SdPublicDownloads.Saved> {
                    SdPublicDownloads.saveRaw(dir, "shared.txt", 9) {
                        firstEntered.countDown()
                        assertTrue(releaseFirst.await(5, TimeUnit.SECONDS))
                        "same-data".byteInputStream()
                    }
                }
            assertTrue(firstEntered.await(5, TimeUnit.SECONDS))
            val secondStarted = AtomicBoolean(false)
            val second =
                executor.submit<SdPublicDownloads.Saved> {
                    SdPublicDownloads.saveRaw(dir, "shared.txt", 9) {
                        secondStarted.set(true)
                        "same-data".byteInputStream()
                    }
                }
            Thread.sleep(75)
            assertFalse("Second same-name save must wait for first save to finish", secondStarted.get())
            releaseFirst.countDown()

            val firstSaved = first.get(5, TimeUnit.SECONDS)
            val secondSaved = second.get(5, TimeUnit.SECONDS)
            assertEquals("shared.txt", firstSaved.displayName)
            assertEquals("shared.txt", secondSaved.displayName)
            assertEquals(1, dir.listFiles()?.size)

            // Different content targeting the same name must not overwrite and must suffix.
            val third = SdPublicDownloads.saveRaw(dir, "shared.txt", 9) { "diff-data".byteInputStream() }
            assertEquals("shared (1).txt", third.displayName)
            assertEquals("same-data", File(dir, "shared.txt").readText())
            assertEquals("diff-data", File(dir, "shared (1).txt").readText())
        } finally {
            releaseFirst.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun copyVerifiedWritesOnceSyncsAndVerifiesPostCloseSize() {
        val inputOpens = AtomicInteger(0)
        val syncCalls = AtomicInteger(0)
        val streamClosed = AtomicBoolean(false)
        val sizeCheckedAfterClose = AtomicBoolean(false)
        val sink =
            object : ByteArrayOutputStream() {
                override fun close() {
                    streamClosed.set(true)
                    super.close()
                }
            }

        copyVerified(
            input = {
                inputOpens.incrementAndGet()
                "hello-sd".byteInputStream()
            },
            output = { sink },
            expectedBytes = 8L,
            sync = { syncCalls.incrementAndGet() },
            destinationSize = {
                sizeCheckedAfterClose.set(streamClosed.get())
                sink.size().toLong()
            },
        )

        assertEquals(1, inputOpens.get())
        assertEquals(1, syncCalls.get())
        assertTrue(sizeCheckedAfterClose.get())
        assertEquals("hello-sd", sink.toString(Charsets.UTF_8))

        // Post-close destination size mismatch must fail.
        val mismatch =
            runCatching {
                copyVerified(
                    input = { "hello-sd".byteInputStream() },
                    output = { ByteArrayOutputStream() },
                    expectedBytes = 8L,
                    sync = {},
                    destinationSize = { 4L },
                )
            }
        assertTrue(mismatch.exceptionOrNull() is IOException)
    }

    @Test
    fun resolveSdVolumeRootUsesCacheAndRetriesOnceOnlyOnMissingOrMismatch() {
        val mockContext = mock(Context::class.java)
        val sdCardA = File(temp.root, "ABCD-1234/Android/data/com.teleflip.app/files").apply { mkdirs() }
        val sdCardB = File(temp.root, "EFGH-5678/Android/data/com.teleflip.app/files").apply { mkdirs() }
        val detections = AtomicInteger(0)
        var currentCard: File? = sdCardA
        StorageManager.sdCardDetector = {
            detections.incrementAndGet()
            currentCard
        }

        // First call populates cache.
        val first = resolveSdVolumeRoot(mockContext, expectedVolumeId = "ABCD-1234")
        assertNotNull(first)
        assertEquals("ABCD-1234", first?.name)
        assertEquals(1, detections.get())

        // Subsequent normal saves reuse cached volume without forceRefresh.
        val cached = resolveSdVolumeRoot(mockContext, expectedVolumeId = "ABCD-1234")
        assertEquals("ABCD-1234", cached?.name)
        assertEquals(1, detections.get())

        // Mismatch against expectedVolumeId triggers a single forceRefresh retry.
        currentCard = sdCardB
        val refreshed = resolveSdVolumeRoot(mockContext, expectedVolumeId = "EFGH-5678")
        assertEquals("EFGH-5678", refreshed?.name)
        assertEquals(2, detections.get())
    }
}
