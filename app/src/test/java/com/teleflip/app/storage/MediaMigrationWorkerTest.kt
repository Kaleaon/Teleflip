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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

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
    fun queuedLegacyMigrationRetainsEverySourceAndDestination() =
        runBlocking {
            val src = File(context.cacheDir, "legacy_source").apply { mkdirs() }
            val dest = File(context.cacheDir, "legacy_target").apply { mkdirs() }
            val source = File(src, "same-name.jpg").apply { writeText("source") }
            val collision = File(dest, "same-name.jpg").apply { writeText("target") }
            val onlySource = File(src, "download.zip").apply { writeText("keep") }
            val worker =
                TestListenableWorkerBuilder<MediaMigrationWorker>(context)
                    .setInputData(
                        workDataOf(
                            MediaMigrationWorker.KEY_SOURCE_DIR to src.absolutePath,
                            MediaMigrationWorker.KEY_TARGET_DIR to dest.absolutePath,
                            MediaMigrationWorker.KEY_TARGET_TYPE to StorageLocationType.SD_CARD.name,
                        ),
                    ).build()
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            assertEquals("source", source.readText())
            assertEquals("target", collision.readText())
            assertEquals("keep", onlySource.readText())
            assertFalse(File(dest, "download.zip").exists())
            assertFalse(MediaMigrationWorker.enqueue(context, src, dest, StorageLocationType.SD_CARD))
            assertFalse(MediaMigrationWorker.isMigrationRunning)
        }
}
