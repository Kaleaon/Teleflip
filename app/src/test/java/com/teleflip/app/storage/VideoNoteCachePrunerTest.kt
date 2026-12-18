// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.ChatOpsFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class VideoNoteCachePrunerTest {
    private lateinit var context: Context
    private val originalTimeProvider = VideoNoteCachePruner.timeProvider
    private val originalSdDispatcher = StorageManager.sdRefreshDispatcher

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        VideoNoteCachePruner.clearActiveForTesting()
        VideoNoteCachePruner.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
    }

    @After
    fun tearDown() {
        VideoNoteCachePruner.clearActiveForTesting()
        VideoNoteCachePruner.timeProvider = originalTimeProvider
        StorageManager.sdRefreshDispatcher = originalSdDispatcher
        StorageManager.invalidateCache()
        File(context.cacheDir, VideoNoteCachePruner.SUBDIR_NAME).deleteRecursively()
    }

    @Test
    fun pruneDirectoryDeletesFilesOlderThan24HoursAndKeepsRecentFiles() {
        val dir = Files.createTempDirectory("vn_prune_age").toFile()
        try {
            val now = 1_700_000_000_000L
            val stale =
                File(dir, "videonote_old.mp4").apply {
                    writeBytes(ByteArray(1024))
                    setLastModified(now - VideoNoteCachePruner.MAX_AGE_MS - 1_000L)
                }
            val fresh =
                File(dir, "videonote_new.mp4").apply {
                    writeBytes(ByteArray(2048))
                    setLastModified(now - 60_000L)
                }

            val result = VideoNoteCachePruner.pruneDirectory(dir, nowMs = now)

            assertEquals(1, result.deletedCount)
            assertEquals(1024L, result.freedBytes)
            assertFalse(stale.exists())
            assertTrue(fresh.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pruneDirectoryTrimsOldestFilesAboveByteCapAndSparesActiveFile() {
        val dir = Files.createTempDirectory("vn_prune_cap").toFile()
        try {
            val now = 1_700_000_000_000L
            val activeFile =
                File(dir, "videonote_active.mp4").apply {
                    writeBytes(ByteArray(400))
                    setLastModified(now - VideoNoteCachePruner.MAX_AGE_MS - 10_000L)
                }
            val oldest =
                File(dir, "videonote_1.mp4").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 30_000L)
                }
            val middle =
                File(dir, "videonote_2.mp4").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 20_000L)
                }
            val newest =
                File(dir, "videonote_3.mp4").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 10_000L)
                }

            VideoNoteCachePruner.markActive(activeFile)
            val result =
                VideoNoteCachePruner.pruneDirectory(
                    dir = dir,
                    nowMs = now,
                    maxAgeMs = VideoNoteCachePruner.MAX_AGE_MS,
                    maxTotalBytes = 1_000L,
                )

            assertTrue("Active recording file must be spared from both age and size pruning", activeFile.exists())
            assertFalse("Oldest file should be evicted first", oldest.exists())
            assertFalse("Second oldest file should be evicted to stay within 1000-byte cap", middle.exists())
            assertTrue("Newest file should be kept within byte cap", newest.exists())
            assertEquals(2, result.deletedCount)
            assertEquals(1_000L, result.freedBytes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun storageManagerWarmCacheAsyncTriggersVideoNotePruningInBackground() {
        val videoNotesDir = File(context.cacheDir, VideoNoteCachePruner.SUBDIR_NAME).apply { mkdirs() }
        val now = 1_700_000_000_000L
        VideoNoteCachePruner.timeProvider = { now }
        val stale =
            File(videoNotesDir, "videonote_stale.mp4").apply {
                writeBytes(ByteArray(512))
                setLastModified(now - VideoNoteCachePruner.MAX_AGE_MS - 5_000L)
            }

        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-vn-warm-prune") }
        val dispatcher = executor.asCoroutineDispatcher()
        StorageManager.sdRefreshDispatcher = dispatcher
        try {
            StorageManager.warmCacheAsync(
                context = context,
                warmConfigs = true,
                warmChatCacheMaxBytes = { ChatCacheLimits.DEFAULT_MAX_BYTES },
            )
            val flushed = CountDownLatch(1)
            executor.submit { flushed.countDown() }
            assertTrue(flushed.await(5, TimeUnit.SECONDS))
            assertFalse("Stale video note should be pruned during warmCacheAsync", stale.exists())
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun chatOpsOptimizeStorageCacheTriggersVideoNotePruningInBackground() {
        val testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        val videoNotesDir = File(context.cacheDir, VideoNoteCachePruner.SUBDIR_NAME).apply { mkdirs() }
        val now = 1_700_000_000_000L
        VideoNoteCachePruner.timeProvider = { now }
        val stale =
            File(videoNotesDir, "videonote_stale_opt.mp4").apply {
                writeBytes(ByteArray(512))
                setLastModified(now - VideoNoteCachePruner.MAX_AGE_MS - 5_000L)
            }

        try {
            val client = mock(Client::class.java)
            doAnswer { invocation ->
                val handler = invocation.arguments[1] as Client.ResultHandler
                handler.onResult(TdApi.StorageStatistics(100L, 1, emptyArray()))
                null
            }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

            val flow =
                ChatOpsFlow(
                    scope = scope,
                    tdClient = { client },
                    context = context,
                    resultHandler = Client.ResultHandler {},
                    tag = "TestTag",
                    messages = MutableStateFlow(emptyMap<Long, List<MessageModel>>()),
                    mutateChat = { _, _ -> false },
                ).apply {
                    ioDispatcher = testDispatcher
                }

            var ok = false
            flow.optimizeStorageCache { success, _, _ -> ok = success }

            assertTrue(ok)
            assertFalse("Stale video note should be pruned during optimizeStorageCache", stale.exists())
        } finally {
            scope.cancel()
            Dispatchers.resetMain()
        }
    }
}
