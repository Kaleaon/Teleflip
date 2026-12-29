// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.ChatOpsFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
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
class StagedUploadCachePrunerTest {
    private lateinit var context: Context
    private val originalTimeProvider = StagedUploadCachePruner.timeProvider
    private val originalSdDispatcher = StorageManager.sdRefreshDispatcher
    private val originalManagerProvider = MediaCachePruneWorker.managerProvider

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StagedUploadCachePruner.clearActiveForTesting()
        StagedUploadCachePruner.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
        MediaCachePruneWorker.managerProvider = { null }
    }

    @After
    fun tearDown() {
        StagedUploadCachePruner.clearActiveForTesting()
        StagedUploadCachePruner.timeProvider = originalTimeProvider
        StorageManager.sdRefreshDispatcher = originalSdDispatcher
        MediaCachePruneWorker.managerProvider = originalManagerProvider
        StorageManager.invalidateCache()
        File(context.cacheDir, StagedUploadCachePruner.SUBDIR_NAME).deleteRecursively()
        context.cacheDir.listFiles()?.forEach { file ->
            if (StagedUploadCachePruner.LEGACY_ROOT_PREFIXES.any { file.name.startsWith(it) }) {
                file.deleteRecursively()
            }
        }
    }

    @Test
    fun pruneDirectoryDeletesFilesOlderThan24HoursAndKeepsRecentFiles() {
        val dir = Files.createTempDirectory("su_prune_age").toFile()
        try {
            val now = 1_700_000_000_000L
            val stale =
                File(dir, "upload_old.jpg").apply {
                    writeBytes(ByteArray(1024))
                    setLastModified(now - StagedUploadCachePruner.MAX_AGE_MS - 1_000L)
                }
            val fresh =
                File(dir, "upload_new.jpg").apply {
                    writeBytes(ByteArray(2048))
                    setLastModified(now - 60_000L)
                }

            val result = StagedUploadCachePruner.pruneDirectory(dir, nowMs = now)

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
        val dir = Files.createTempDirectory("su_prune_cap").toFile()
        try {
            val now = 1_700_000_000_000L
            val activeFile =
                File(dir, "share_active.jpg").apply {
                    writeBytes(ByteArray(400))
                    setLastModified(now - StagedUploadCachePruner.MAX_AGE_MS - 10_000L)
                }
            val oldest =
                File(dir, "upload_1.jpg").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 30_000L)
                }
            val middle =
                File(dir, "paste-20261215-120000.txt").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 20_000L)
                }
            val newest =
                File(dir, "group_photo_3.jpg").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 10_000L)
                }

            StagedUploadCachePruner.markActive(activeFile)
            val result =
                StagedUploadCachePruner.pruneDirectory(
                    dir = dir,
                    nowMs = now,
                    maxAgeMs = StagedUploadCachePruner.MAX_AGE_MS,
                    maxTotalBytes = 1_000L,
                )

            assertTrue("Active staged file must be spared from both age and size pruning", activeFile.exists())
            assertFalse("Oldest inactive file should be evicted first", oldest.exists())
            assertFalse("Second oldest inactive file should be evicted to stay within 1000-byte cap", middle.exists())
            assertTrue("Newest file should be kept within byte cap", newest.exists())
            assertEquals(2, result.deletedCount)
            assertEquals(1_000L, result.freedBytes)

            // Once unmarked, stale active file becomes eligible for pruning.
            StagedUploadCachePruner.unmarkActive(activeFile)
            val afterUnmark = StagedUploadCachePruner.pruneDirectory(dir, nowMs = now)
            assertEquals(1, afterUnmark.deletedCount)
            assertFalse(activeFile.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pruneCacheRootsEnforcesByteCapAcrossInternalAndSdCacheRoots() {
        val internalRoot = Files.createTempDirectory("su_internal").toFile()
        val sdRoot = Files.createTempDirectory("su_sd").toFile()
        try {
            val now = 1_700_000_000_000L
            val internalStaged = File(internalRoot, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }
            val sdStaged = File(sdRoot, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }

            val f1 =
                File(internalStaged, "upload_1.jpg").apply {
                    writeBytes(ByteArray(600))
                    setLastModified(now - 40_000L)
                }
            val f2 =
                File(sdStaged, "upload_2.jpg").apply {
                    writeBytes(ByteArray(600))
                    setLastModified(now - 30_000L)
                }
            val f3 =
                File(internalStaged, "upload_3.jpg").apply {
                    writeBytes(ByteArray(600))
                    setLastModified(now - 20_000L)
                }
            val f4 =
                File(sdStaged, "upload_4.jpg").apply {
                    writeBytes(ByteArray(600))
                    setLastModified(now - 10_000L)
                }

            val result =
                StagedUploadCachePruner.pruneCacheRoots(
                    cacheRoots = listOf(internalRoot, sdRoot),
                    nowMs = now,
                    maxTotalBytes = 1_200L,
                )

            assertEquals(2, result.deletedCount)
            assertEquals(1_200L, result.freedBytes)
            assertFalse(f1.exists())
            assertFalse(f2.exists())
            assertTrue(f3.exists())
            assertTrue(f4.exists())
        } finally {
            internalRoot.deleteRecursively()
            sdRoot.deleteRecursively()
        }
    }

    @Test
    fun pruneCacheRootsSweepsLegacyRootPrefixesAndSparesChatCacheDirectoriesAndSymlinks() {
        val cacheRoot = Files.createTempDirectory("su_legacy_root").toFile()
        val outsideTarget = Files.createTempFile("su_symlink_target", ".txt").toFile()
        try {
            val now = 1_700_000_000_000L
            val staleTime = now - StagedUploadCachePruner.MAX_AGE_MS - 5_000L
            outsideTarget.writeBytes(ByteArray(256))

            val legacyFiles =
                listOf(
                    File(cacheRoot, "upload_123.jpg"),
                    File(cacheRoot, "share_456.pdf"),
                    File(cacheRoot, "paste-20261215-100000.txt"),
                    File(cacheRoot, "group_photo_789.jpg"),
                    File(cacheRoot, "profile_photo_012.jpg"),
                ).onEach {
                    it.writeBytes(ByteArray(300))
                    it.setLastModified(staleTime)
                }

            val unrelatedRootFile =
                File(cacheRoot, "unrelated_cache.bin").apply {
                    writeBytes(ByteArray(300))
                    setLastModified(staleTime)
                }
            val legacyPrefixDir =
                File(cacheRoot, "upload_nested_dir").apply {
                    mkdirs()
                    setLastModified(staleTime)
                }
            val legacyPrefixSymlink = File(cacheRoot, "share_symlink.jpg")
            Files.createSymbolicLink(legacyPrefixSymlink.toPath(), outsideTarget.toPath())

            val chatCacheFile =
                File(cacheRoot, ChatCacheStore.CHATS_FILE).apply {
                    writeText("[]")
                    setLastModified(staleTime)
                }
            val chatCacheMeta =
                File(cacheRoot, ChatCacheStore.META_FILE).apply {
                    writeText("{}")
                    setLastModified(staleTime)
                }
            val chatCacheAcct2 =
                File(cacheRoot, "chatcache-acct2").apply {
                    mkdirs()
                    setLastModified(staleTime)
                }
            val stagedDir = File(cacheRoot, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }
            val ownedInsideStaged =
                File(stagedDir, ChatCacheStore.CHATS_FILE).apply {
                    writeText("[]")
                    setLastModified(staleTime)
                }

            val result = StagedUploadCachePruner.pruneCacheRoots(listOf(cacheRoot), nowMs = now)

            assertEquals(legacyFiles.size, result.deletedCount)
            assertEquals(legacyFiles.size * 300L, result.freedBytes)
            legacyFiles.forEach { assertFalse("Legacy file ${it.name} should be pruned", it.exists()) }
            assertTrue("Unrelated root file must not be touched", unrelatedRootFile.exists())
            assertTrue("Directory matching legacy prefix must be skipped", legacyPrefixDir.isDirectory)
            assertTrue("Symlink matching legacy prefix must be skipped", Files.isSymbolicLink(legacyPrefixSymlink.toPath()))
            assertTrue("Symlink target must remain intact", outsideTarget.exists())
            assertTrue("ChatCacheStore chats.jsonl must never be deleted", chatCacheFile.exists())
            assertTrue("ChatCacheStore meta.json must never be deleted", chatCacheMeta.exists())
            assertTrue("ChatCacheStore account dir must never be deleted", chatCacheAcct2.isDirectory)
            assertTrue("ChatCacheStore-owned name must be skipped even inside staged_uploads", ownedInsideStaged.exists())
        } finally {
            cacheRoot.deleteRecursively()
            outsideTarget.delete()
        }
    }

    @Test
    fun storageManagerWarmCacheAsyncTriggersStagedUploadAndLegacyRootPruning() {
        val stagedDir = File(context.cacheDir, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }
        val now = 1_700_000_000_000L
        StagedUploadCachePruner.timeProvider = { now }
        val staleStaged =
            File(stagedDir, "upload_warm_stale.jpg").apply {
                writeBytes(ByteArray(512))
                setLastModified(now - StagedUploadCachePruner.MAX_AGE_MS - 5_000L)
            }
        val staleLegacy =
            File(context.cacheDir, "paste-20261215-010203.txt").apply {
                writeBytes(ByteArray(256))
                setLastModified(now - StagedUploadCachePruner.MAX_AGE_MS - 5_000L)
            }

        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-su-warm-prune") }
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
            assertFalse("Stale staged upload should be pruned during warmCacheAsync", staleStaged.exists())
            assertFalse("Stale legacy root file should be pruned during warmCacheAsync", staleLegacy.exists())
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun mediaCachePruneWorkerDoWorkTriggersStagedUploadAndLegacyRootPruning(): Unit =
        runBlocking {
            val stagedDir = File(context.cacheDir, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }
            val now = 1_700_000_000_000L
            StagedUploadCachePruner.timeProvider = { now }
            val staleStaged =
                File(stagedDir, "share_worker_stale.mp4").apply {
                    writeBytes(ByteArray(512))
                    setLastModified(now - StagedUploadCachePruner.MAX_AGE_MS - 5_000L)
                }
            val staleLegacy =
                File(context.cacheDir, "profile_photo_worker_stale.jpg").apply {
                    writeBytes(ByteArray(256))
                    setLastModified(now - StagedUploadCachePruner.MAX_AGE_MS - 5_000L)
                }
            MediaCachePruneWorker.managerProvider = { null }

            val worker = TestListenableWorkerBuilder<MediaCachePruneWorker>(context).build()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertFalse("Stale staged upload should be pruned during MediaCachePruneWorker.doWork", staleStaged.exists())
            assertFalse("Stale legacy root file should be pruned during MediaCachePruneWorker.doWork", staleLegacy.exists())
        }

    @Test
    fun fallbackCachePruneIncludesStagedUploadsAndRespectsActiveFiles() {
        val root = Files.createTempDirectory("su_fallback").toFile()
        try {
            val now = 1_700_000_000_000L
            val stagedDir = File(root, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }
            val activeStaged =
                File(stagedDir, "upload_active.jpg").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 600_000L)
                }
            val oldStaged =
                File(stagedDir, "upload_old.jpg").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 500_000L)
                }
            val freshStaged =
                File(stagedDir, "upload_fresh.jpg").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 10_000L)
                }

            StagedUploadCachePruner.markActive(activeStaged)
            StorageManager.pruneFallbackCacheDirectory(
                root = root,
                nowMs = now,
                maxTotalBytes = 1_000L,
            )

            assertTrue("Active staged file must be protected during fallback prune", activeStaged.exists())
            assertFalse("Old inactive staged file should be pruned during fallback prune", oldStaged.exists())
            assertTrue("Fresh staged file within 120s cutoff should remain", freshStaged.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun chatOpsOptimizeStorageCacheTriggersStagedUploadPruningInBackground() {
        val testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        val stagedDir = File(context.cacheDir, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }
        val now = 1_700_000_000_000L
        StagedUploadCachePruner.timeProvider = { now }
        val stale =
            File(stagedDir, "upload_stale_opt.jpg").apply {
                writeBytes(ByteArray(512))
                setLastModified(now - StagedUploadCachePruner.MAX_AGE_MS - 5_000L)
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
            assertFalse("Stale staged upload should be pruned during optimizeStorageCache", stale.exists())
        } finally {
            scope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun repeatedStagedUploadsStayBoundedWithinCapComparedToUnprunedGrowth() {
        val unprunedRoot = Files.createTempDirectory("su_before").toFile()
        val prunedRoot = Files.createTempDirectory("su_after").toFile()
        try {
            val capBytes = 4_096L
            val uploadSize = 1_024
            val sendCount = 12
            val baseTime = 1_700_000_000_000L
            val prunedStagedDir = File(prunedRoot, StagedUploadCachePruner.SUBDIR_NAME).apply { mkdirs() }

            for (i in 0 until sendCount) {
                val ts = baseTime + i * 1_000L
                File(unprunedRoot, "upload_$i.jpg").apply {
                    writeBytes(ByteArray(uploadSize))
                    setLastModified(ts)
                }
                File(prunedStagedDir, "upload_$i.jpg").apply {
                    writeBytes(ByteArray(uploadSize))
                    setLastModified(ts)
                }
                StagedUploadCachePruner.pruneCacheRoots(
                    cacheRoots = listOf(prunedRoot),
                    nowMs = ts,
                    maxTotalBytes = capBytes,
                )
            }

            val unprunedTotal = unprunedRoot.listFiles()?.sumOf { it.length() } ?: 0L
            val prunedTotal = prunedStagedDir.listFiles()?.sumOf { it.length() } ?: 0L

            assertEquals("Before pruning, cache grows linearly with send count", sendCount * uploadSize.toLong(), unprunedTotal)
            assertTrue("After pruning, staged uploads must stay at or below cap ($prunedTotal <= $capBytes)", prunedTotal <= capBytes)
            assertEquals(capBytes, prunedTotal)
        } finally {
            unprunedRoot.deleteRecursively()
            prunedRoot.deleteRecursively()
        }
    }
}
