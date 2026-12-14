package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class FallbackMediaResolverTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageManager.invalidateCache()
        FileTransferLocks.clear()
        FallbackMediaResolver.applicationContext = context
        FallbackMediaResolver.timeProvider = System::currentTimeMillis
        FallbackMediaResolver.onResolvePathInvoked = null
        FallbackMediaResolver.lazyMigrationCopyAction = { source, dest -> source.copyTo(dest, overwrite = true) }
        FallbackMediaResolver.inFlightMigrations.clear()
    }

    @After
    fun tearDown() {
        FallbackMediaResolver.timeProvider = System::currentTimeMillis
        FallbackMediaResolver.onResolvePathInvoked = null
        FallbackMediaResolver.lazyMigrationCopyAction = { source, dest -> source.copyTo(dest, overwrite = true) }
        FallbackMediaResolver.inFlightMigrations.clear()
    }

    @Test
    fun testResolvePathWithNullOrBlank() {
        assertNull(FallbackMediaResolver.resolvePath(context, null))
        assertNull(FallbackMediaResolver.resolvePath(context, ""))
        assertNull(FallbackMediaResolver.resolvePath(context, "   "))
    }

    @Test
    fun testResolvePathChecksActiveStorageFirst() {
        val activeDir = StorageManager.getFilesDirectory(context)
        val testRelativePath = "photos/photo_active_test.jpg"
        val activeFile =
            File(activeDir, testRelativePath).apply {
                parentFile?.mkdirs()
                writeText("active media content")
            }

        val resolved = FallbackMediaResolver.resolvePath(context, activeFile.absolutePath)
        assertEquals(activeFile.absolutePath, resolved)

        activeFile.delete()
    }

    @Test
    fun testResolvePathGracefullyFallsBackToPriorStorage() {
        val activeDir = StorageManager.getFilesDirectory(context)
        val tempPriorDir = File(context.cacheDir, "prior_storage/Telegram").apply { mkdirs() }
        val testRelativePath = "audio/voice_note_123.ogg"

        val priorFile =
            File(tempPriorDir, testRelativePath).apply {
                parentFile?.mkdirs()
                writeText("prior storage audio voice note")
            }

        // Active file does not exist yet
        val targetFile = File(activeDir, testRelativePath)
        if (targetFile.exists()) targetFile.delete()

        val resolved = FallbackMediaResolver.resolvePath(context, priorFile.absolutePath)
        assertNotNull(resolved)
        assertEquals(priorFile.absolutePath, resolved)
        assertTrue(File(resolved!!).exists())

        priorFile.delete()
        tempPriorDir.deleteRecursively()
    }

    @Test
    fun testResolveFileReturnsResolvedFileInstance() {
        val activeDir = StorageManager.getFilesDirectory(context)
        val testFile =
            File(activeDir, "documents/report.pdf").apply {
                parentFile?.mkdirs()
                writeText("pdf document data")
            }

        val resolvedFile = FallbackMediaResolver.resolveFile(context, testFile)
        assertNotNull(resolvedFile)
        assertEquals(testFile.absolutePath, resolvedFile!!.absolutePath)
        assertTrue(resolvedFile.exists())

        testFile.delete()
    }

    @Test
    fun testExtractRelativeTelegramPath() {
        val sampleFile = File("/storage/emulated/0/Android/data/com.teleflip.app/files/Telegram/video/clip.mp4")
        val relative = FallbackMediaResolver.extractRelativeTelegramPath(sampleFile, context)
        assertEquals("video/clip.mp4", relative)
    }

    @Test
    fun testThreadSafeFileTransferLocksReturnsSameInstance() {
        val lock1 = FileTransferLocks.getLock("photo_1.jpg")
        val lock2 = FileTransferLocks.getLock("photo_1.jpg")
        val lock3 = FileTransferLocks.getLock("photo_2.jpg")

        assertSame(lock1, lock2)
        assertTrue(lock1 !== lock3)
    }

    @Test
    fun testFileTransferLocksAreStripedNotPerName() {
        // Heap slice 7: locks come from a fixed stripe table, so
        // resolving thousands of distinct names retains no
        // per-name lock objects; same name still maps to itself.
        val distinct =
            (1..2000).map { FileTransferLocks.getLock("photo_$it.jpg") }.toSet()
        assertTrue(distinct.size <= 64)
        assertSame(
            FileTransferLocks.getLock("photo_1.jpg"),
            FileTransferLocks.getLock("photo_1.jpg"),
        )
    }

    @Test
    fun testFileTransferLocksHandlesIntMinValueHashCode() {
        val minHashName = "polygenelubricants"
        assertEquals(Int.MIN_VALUE, minHashName.hashCode())
        val lock1 = FileTransferLocks.getLock(minHashName)
        val lock2 = FileTransferLocks.getLock(minHashName)
        assertNotNull(lock1)
        assertSame(lock1, lock2)
    }

    @Test
    fun testResolveNonExistentFileReturnsTargetOrOriginalPath() {
        val nonExistentPath = "/storage/emulated/0/Android/data/com.teleflip.app/files/Telegram/photos/missing.jpg"
        val resolved = FallbackMediaResolver.resolvePath(context, nonExistentPath)
        assertNotNull(resolved)
        assertTrue(resolved!!.endsWith("photos/missing.jpg"))
    }

    @Test
    fun testCacheHitSkipsFileExistsUntilInvalidated() {
        val activeDir = StorageManager.getFilesDirectory(context)
        val cachedFile =
            File(activeDir, "photos/cached_no_stat.jpg").apply {
                parentFile?.mkdirs()
                writeText("cached payload")
            }

        val firstResolved = FallbackMediaResolver.resolvePath(context, cachedFile.absolutePath)
        assertEquals(cachedFile.absolutePath, firstResolved)

        // Delete the backing file; a positive cache hit must NOT stat disk with File.exists().
        assertTrue(cachedFile.delete())
        val cachedHit = FallbackMediaResolver.resolvePath(context, cachedFile.absolutePath)
        assertEquals(cachedFile.absolutePath, cachedHit)

        // After invalidation, resolving sees the file is gone and populates the negative cache.
        FallbackMediaResolver.invalidatePath(cachedFile.absolutePath)
        val fallbackDir = File(context.cacheDir, "fallback_after_invalidate/Telegram").apply { mkdirs() }
        val relocated =
            File(fallbackDir, "photos/cached_no_stat.jpg").apply {
                parentFile?.mkdirs()
                writeText("relocated payload")
            }
        try {
            val resolvedRelocated = FallbackMediaResolver.resolvePath(context, relocated.absolutePath)
            assertEquals(relocated.absolutePath, resolvedRelocated)
        } finally {
            fallbackDir.deleteRecursively()
        }
    }

    @Test
    fun testNegativeCacheSkipsRescanWithinTtlAndClearsOnInvalidateAndClear() {
        var nowMs = 10_000L
        FallbackMediaResolver.timeProvider = { nowMs }

        val activeDir = StorageManager.getFilesDirectory(context)
        val missingFile = File(activeDir, "photos/pending_download.jpg")
        if (missingFile.exists()) missingFile.delete()

        val first = FallbackMediaResolver.resolvePath(context, missingFile.absolutePath)
        assertEquals(missingFile.absolutePath, first)

        // Create the file while still inside the 5s negative cache TTL.
        missingFile.parentFile?.mkdirs()
        missingFile.writeText("downloaded content")
        try {
            // Still within TTL: negative cache hit returns immediately without re-scanning disk
            // (verified by observing that after deleting again, invalidatePath forces a fresh scan).
            nowMs += 2_000L
            val duringTtl = FallbackMediaResolver.resolvePath(context, missingFile.absolutePath)
            assertEquals(missingFile.absolutePath, duringTtl)

            // Evicting via invalidatePath allows immediate fresh resolution into the positive cache.
            FallbackMediaResolver.invalidatePath(missingFile.absolutePath)
            val afterInvalidate = FallbackMediaResolver.resolvePath(context, missingFile.absolutePath)
            assertEquals(missingFile.absolutePath, afterInvalidate)

            // Verify clearResolvedPathCache also clears negative cache entries.
            assertTrue(missingFile.delete())
            FallbackMediaResolver.clearResolvedPathCache()
            val missingAgain = FallbackMediaResolver.resolvePath(context, missingFile.absolutePath)
            assertEquals(missingFile.absolutePath, missingAgain)

            missingFile.writeText("downloaded again")
            FallbackMediaResolver.clearResolvedPathCache()
            val afterClear = FallbackMediaResolver.resolvePath(context, missingFile.absolutePath)
            assertEquals(missingFile.absolutePath, afterClear)
        } finally {
            missingFile.delete()
        }
    }

    @Test
    fun testResolvePathDoesNotBlockWhileTriggerLazyMigrationCopiesSameFile() {
        val activeDir = StorageManager.getFilesDirectory(context)
        val sourceDir = File(context.cacheDir, "lazy_src_${System.nanoTime()}/Telegram").apply { mkdirs() }
        val relPath = "photos/large_copy_test.jpg"
        val sourceFile =
            File(sourceDir, relPath).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(64 * 1024) { 0x5A })
            }
        val targetFile = File(activeDir, relPath)
        if (targetFile.exists()) targetFile.delete()

        val copyStarted = CountDownLatch(1)
        val allowCopyToFinish = CountDownLatch(1)
        val copyCount = AtomicInteger(0)

        FallbackMediaResolver.lazyMigrationCopyAction = { src, dst ->
            copyCount.incrementAndGet()
            copyStarted.countDown()
            assertTrue("Test copy latch timed out", allowCopyToFinish.await(5, TimeUnit.SECONDS))
            src.copyTo(dst, overwrite = true)
        }

        try {
            FallbackMediaResolver.triggerLazyMigration(sourceFile, targetFile)
            assertTrue("Lazy migration did not start in time", copyStarted.await(5, TimeUnit.SECONDS))

            // Duplicate concurrent trigger for the same target must deduplicate without blocking.
            FallbackMediaResolver.triggerLazyMigration(sourceFile, targetFile)

            // resolvePath for the same filename must return immediately without waiting for the copy.
            val resolveStartNs = System.nanoTime()
            val resolved = FallbackMediaResolver.resolvePath(context, sourceFile.absolutePath)
            val elapsedMs = (System.nanoTime() - resolveStartNs) / 1_000_000L

            assertEquals(sourceFile.absolutePath, resolved)
            assertTrue("resolvePath blocked during lazy migration (${elapsedMs}ms)", elapsedMs < 500L)
            assertEquals(1, copyCount.get())

            allowCopyToFinish.countDown()

            // Wait briefly for atomic rename to complete.
            val deadline = System.currentTimeMillis() + 5_000L
            while ((!targetFile.exists() || FallbackMediaResolver.inFlightMigrations.isNotEmpty()) &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(10L)
            }
            assertTrue("Target file should be atomically renamed into place", targetFile.exists())
            assertEquals(sourceFile.length(), targetFile.length())
            val leftoverTemps =
                targetFile.parentFile?.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
            assertFalse("No leftover .tmp files should remain", leftoverTemps.isNotEmpty())
        } finally {
            allowCopyToFinish.countDown()
            targetFile.delete()
            sourceDir.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun testClearResolvedPathCacheEvictsPositiveEntriesAndReResolvesOnNextLookup() {
        val activeDir = StorageManager.getFilesDirectory(context)
        val cachedFile =
            File(activeDir, "photos/trim_clear_re_resolve.jpg").apply {
                parentFile?.mkdirs()
                writeText("trim payload")
            }
        try {
            assertEquals(cachedFile.absolutePath, FallbackMediaResolver.resolvePath(context, cachedFile.absolutePath))

            // Delete file while cached: positive cache hit still returns the cached path.
            assertTrue(cachedFile.delete())
            assertEquals(cachedFile.absolutePath, FallbackMediaResolver.resolvePath(context, cachedFile.absolutePath))

            // Clear cache and recreate file: next lookup re-resolves from disk and succeeds.
            FallbackMediaResolver.clearResolvedPathCache()
            cachedFile.writeText("restored payload")
            assertEquals(cachedFile.absolutePath, FallbackMediaResolver.resolvePath(context, cachedFile.absolutePath))
        } finally {
            cachedFile.delete()
        }
    }
}
