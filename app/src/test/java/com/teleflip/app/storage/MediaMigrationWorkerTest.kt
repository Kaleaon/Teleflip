package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class MediaMigrationWorkerTest {
    private lateinit var context: Context
    private lateinit var originalDetector: (Context) -> File?

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalDetector = StorageManager.sdCardDetector
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
        MediaMigrationWorker.resetStateForTests()
        val config =
            androidx.work.Configuration.Builder()
                .setMinimumLoggingLevel(android.util.Log.DEBUG)
                .setExecutor(androidx.work.testing.SynchronousExecutor())
                .build()
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    @After
    fun tearDown() {
        StorageManager.sdCardDetector = originalDetector
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
        MediaMigrationWorker.resetStateForTests()
    }

    @Test
    fun testMigrationCopiesFilesAndCleansUpSource() {
        runBlocking {
            val srcDir = File(context.cacheDir, "test_migration_src_${System.currentTimeMillis()}").apply { mkdirs() }
            val targetDir = File(context.cacheDir, "test_migration_dst_${System.currentTimeMillis()}").apply { mkdirs() }

            val subDir = File(srcDir, "photos").apply { mkdirs() }
            val file1 = File(subDir, "photo1.jpg").apply { writeText("photo-data-1") }
            val file2 = File(srcDir, "doc.txt").apply { writeText("document-data-2") }

            val inputData =
                workDataOf(
                    MediaMigrationWorker.KEY_SOURCE_DIR to srcDir.absolutePath,
                    MediaMigrationWorker.KEY_TARGET_DIR to targetDir.absolutePath,
                    MediaMigrationWorker.KEY_TARGET_TYPE to StorageLocationType.INTERNAL.name,
                )

            val worker =
                TestListenableWorkerBuilder<MediaMigrationWorker>(context)
                    .setInputData(inputData)
                    .build()

            val result = worker.doWork()
            assertEquals(ListenableWorker.Result.success(), result)

            val migratedFile1 = File(targetDir, "photos/photo1.jpg")
            val migratedFile2 = File(targetDir, "doc.txt")

            assertTrue(migratedFile1.exists())
            assertEquals("photo-data-1", migratedFile1.readText())

            assertTrue(migratedFile2.exists())
            assertEquals("document-data-2", migratedFile2.readText())

            // Source files must be cleaned up
            assertFalse(file1.exists())
            assertFalse(file2.exists())

            srcDir.deleteRecursively()
            targetDir.deleteRecursively()
        }
    }

    @Test
    fun testNonExistentSourceDirectoryReturnsSuccessGracefully() {
        runBlocking {
            val nonExistentSrc = File(context.cacheDir, "non_existent_dir_${System.currentTimeMillis()}")
            val targetDir = File(context.cacheDir, "target_${System.currentTimeMillis()}").apply { mkdirs() }

            val inputData =
                workDataOf(
                    MediaMigrationWorker.KEY_SOURCE_DIR to nonExistentSrc.absolutePath,
                    MediaMigrationWorker.KEY_TARGET_DIR to targetDir.absolutePath,
                    MediaMigrationWorker.KEY_TARGET_TYPE to StorageLocationType.INTERNAL.name,
                )

            val worker =
                TestListenableWorkerBuilder<MediaMigrationWorker>(context)
                    .setInputData(inputData)
                    .build()

            val result = worker.doWork()
            assertEquals(ListenableWorker.Result.success(), result)

            targetDir.deleteRecursively()
        }
    }

    @Test
    fun testMigrationPreventsConcurrentRequests() {
        val srcDir = File(context.cacheDir, "src_test").apply { mkdirs() }
        val targetDir = File(context.cacheDir, "target_test").apply { mkdirs() }

        assertFalse(MediaMigrationWorker.isMigrationRunning)
        val enqueued =
            MediaMigrationWorker.enqueue(
                context = context,
                sourceDir = srcDir,
                targetDir = targetDir,
                targetType = StorageLocationType.INTERNAL,
            )
        assertTrue(enqueued)

        // When migration is running, concurrent requests are rejected
        MediaMigrationWorker.setMigrationRunningForTests(true)

        assertTrue(MediaMigrationWorker.isMigrationRunning)
        val duplicateEnqueued =
            MediaMigrationWorker.enqueue(
                context = context,
                sourceDir = srcDir,
                targetDir = targetDir,
                targetType = StorageLocationType.INTERNAL,
            )
        assertFalse(duplicateEnqueued)

        srcDir.deleteRecursively()
        targetDir.deleteRecursively()
    }

    @Test
    fun testHealthySdMigrationDoesNotScaleProbesWithFileCount() {
        runBlocking {
            val probeCount = AtomicInteger(0)
            val currentTime = 1_000_000L
            val baseDir = File(context.cacheDir, "sd_probe_count_${System.nanoTime()}").apply { mkdirs() }
            val srcDir = File(baseDir, "internal").apply { mkdirs() }
            val fakeSdDir = File(baseDir, "sdcard").apply { mkdirs() }
            val targetDir = File(fakeSdDir, "Telegram").apply { mkdirs() }

            try {
                StorageManager.timeProvider = { currentTime }
                StorageManager.sdCardDetector = {
                    probeCount.incrementAndGet()
                    fakeSdDir
                }
                StorageManager.invalidateCache()

                val fileCount = 12
                for (i in 0 until fileCount) {
                    val subDir = File(srcDir, "dir_${i % 3}").apply { mkdirs() }
                    File(subDir, "file_$i.dat").writeText("payload-$i")
                }

                val inputData =
                    workDataOf(
                        MediaMigrationWorker.KEY_SOURCE_DIR to srcDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_DIR to targetDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_TYPE to StorageLocationType.SD_CARD.name,
                    )

                val worker =
                    TestListenableWorkerBuilder<MediaMigrationWorker>(context)
                        .setInputData(inputData)
                        .build()

                val result = worker.doWork()
                assertEquals(ListenableWorker.Result.success(), result)
                assertEquals(1, probeCount.get())

                for (i in 0 until fileCount) {
                    val migrated = File(targetDir, "dir_${i % 3}/file_$i.dat")
                    assertTrue(migrated.exists())
                    assertEquals("payload-$i", migrated.readText())
                }
            } finally {
                baseDir.deleteRecursively()
            }
        }
    }

    @Test
    fun testSdToInternalMigrationHoistsPathCheckAndCachesProbes() {
        runBlocking {
            val probeCount = AtomicInteger(0)
            val currentTime = 2_000_000L
            val baseDir = File(context.cacheDir, "sd_to_internal_${System.nanoTime()}").apply { mkdirs() }
            val fakeSdDir = File(baseDir, "sdcard").apply { mkdirs() }
            val srcDir = File(fakeSdDir, "Telegram").apply { mkdirs() }
            val targetDir = File(baseDir, "internal").apply { mkdirs() }

            try {
                StorageManager.timeProvider = { currentTime }
                StorageManager.sdCardDetector = {
                    probeCount.incrementAndGet()
                    fakeSdDir
                }
                StorageManager.invalidateCache()

                val fileCount = 10
                for (i in 0 until fileCount) {
                    File(srcDir, "media_$i.jpg").writeText("img-$i")
                }

                val inputData =
                    workDataOf(
                        MediaMigrationWorker.KEY_SOURCE_DIR to srcDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_DIR to targetDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_TYPE to StorageLocationType.INTERNAL.name,
                    )

                val worker =
                    TestListenableWorkerBuilder<MediaMigrationWorker>(context)
                        .setInputData(inputData)
                        .build()

                val result = worker.doWork()
                assertEquals(ListenableWorker.Result.success(), result)
                assertEquals(1, probeCount.get())

                for (i in 0 until fileCount) {
                    val migrated = File(targetDir, "media_$i.jpg")
                    assertTrue(migrated.exists())
                    assertEquals("img-$i", migrated.readText())
                }
            } finally {
                baseDir.deleteRecursively()
            }
        }
    }

    @Test
    fun testMidMigrationSdDisappearanceTriggersForcedProbeAndRetry() {
        runBlocking {
            val probeCount = AtomicInteger(0)
            val currentTime = 3_000_000L
            val baseDir = File(context.cacheDir, "sd_unmount_${System.nanoTime()}").apply { mkdirs() }
            val srcDir = File(baseDir, "internal").apply { mkdirs() }
            val fakeSdDir = File(baseDir, "sdcard").apply { mkdirs() }
            val targetDir = File(fakeSdDir, "Telegram").apply { mkdirs() }

            try {
                MediaMigrationWorker.sdRetryDelayMs = 1L
                StorageManager.timeProvider = { currentTime }
                StorageManager.sdCardDetector = {
                    // First probe populates cache as mounted; subsequent forced probes see unmounted SD card
                    if (probeCount.incrementAndGet() == 1) fakeSdDir else null
                }
                StorageManager.invalidateCache()

                // First file migrates cleanly; second file's destination parent collides with a regular file
                // to simulate a mid-migration write failure while the SD availability cache is still warm.
                val okDir = File(srcDir, "a_ok").apply { mkdirs() }
                val okFile = File(okDir, "first.jpg").apply { writeText("ok-data") }
                val failDir = File(srcDir, "b_fail").apply { mkdirs() }
                val failFile = File(failDir, "second.jpg").apply { writeText("fail-data") }
                File(targetDir, "b_fail").writeText("blocks-subdir-creation")

                val inputData =
                    workDataOf(
                        MediaMigrationWorker.KEY_SOURCE_DIR to srcDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_DIR to targetDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_TYPE to StorageLocationType.SD_CARD.name,
                    )

                val worker =
                    TestListenableWorkerBuilder<MediaMigrationWorker>(context)
                        .setInputData(inputData)
                        .build()

                val result = worker.doWork()
                assertEquals(ListenableWorker.Result.retry(), result)

                // 1 initial cached probe + 1 forced verification probe + MAX_SD_RETRY_COUNT retry probes
                // (no redundant extra probe after the retry loop exits)
                assertEquals(2 + MediaMigrationWorker.MAX_SD_RETRY_COUNT, probeCount.get())
                assertTrue(failFile.exists())
                assertFalse(okFile.exists() && File(targetDir, "a_ok/first.jpg").exists())
            } finally {
                baseDir.deleteRecursively()
            }
        }
    }

    @Test
    fun testUnmountedSdRootWithWarmCacheTriggersForcedProbeAndRetry() {
        runBlocking {
            val probeCount = AtomicInteger(0)
            val currentTime = 4_000_000L
            val baseDir = File(context.cacheDir, "sd_root_gone_${System.nanoTime()}").apply { mkdirs() }
            val srcDir = File(baseDir, "internal").apply { mkdirs() }
            val fakeSdDir = File(baseDir, "sdcard").apply { mkdirs() }
            val targetDir = File(fakeSdDir, "Telegram").apply { mkdirs() }

            try {
                MediaMigrationWorker.sdRetryDelayMs = 1L
                StorageManager.timeProvider = { currentTime }
                var sdMounted = true
                StorageManager.sdCardDetector = {
                    probeCount.incrementAndGet()
                    if (sdMounted) fakeSdDir else null
                }
                StorageManager.invalidateCache()

                // Warm the SD cache while mounted, then unmount and remove the SD root directory.
                assertTrue(StorageManager.isSdCardAvailable(context))
                assertEquals(1, probeCount.get())
                sdMounted = false
                targetDir.deleteRecursively()

                val file = File(srcDir, "photo.jpg").apply { writeText("photo-bytes") }

                val inputData =
                    workDataOf(
                        MediaMigrationWorker.KEY_SOURCE_DIR to srcDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_DIR to targetDir.absolutePath,
                        MediaMigrationWorker.KEY_TARGET_TYPE to StorageLocationType.SD_CARD.name,
                    )

                val worker =
                    TestListenableWorkerBuilder<MediaMigrationWorker>(context)
                        .setInputData(inputData)
                        .build()

                val result = worker.doWork()
                assertEquals(ListenableWorker.Result.retry(), result)

                // 1 warm-up probe + 1 initial forced probe + MAX_SD_RETRY_COUNT retry probes
                assertEquals(2 + MediaMigrationWorker.MAX_SD_RETRY_COUNT, probeCount.get())
                assertTrue(file.exists())
            } finally {
                baseDir.deleteRecursively()
            }
        }
    }
}
