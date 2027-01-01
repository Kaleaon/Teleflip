package com.teleflip.app.storage

import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class StorageManagerTest {
    private lateinit var context: Context
    private lateinit var originalDetector: (Context) -> File?

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalDetector = StorageManager.sdCardDetector
        StorageManager.invalidateCache()
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.sdRefreshDispatcher = kotlinx.coroutines.Dispatchers.IO
    }

    @After
    fun tearDown() {
        StorageManager.sdCardDetector = originalDetector
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.sdRefreshDispatcher = kotlinx.coroutines.Dispatchers.IO
        StorageManager.invalidateCache()
    }

    @Test
    fun testConsecutiveInvocations() {
        val sdCardAvailable = StorageManager.isSdCardAvailable(context)
        assertEquals(sdCardAvailable, StorageManager.isSdCardAvailable(context))

        val selectedStorage = StorageManager.getSelectedStorageType(context)
        assertNotNull(selectedStorage)

        val filesDir = StorageManager.getFilesDirectory(context)
        assertNotNull(filesDir)

        val downloadDir = StorageManager.getDownloadDirectory(context)
        assertNotNull(downloadDir)
    }

    @Test
    fun testSetSelectedStorageType() {
        val result = StorageManager.setSelectedStorageType(context, StorageLocationType.INTERNAL)
        assertTrue(result)
        assertEquals(StorageLocationType.INTERNAL, StorageManager.getSelectedStorageType(context))
    }

    @Test
    fun testGetFilesDirectoryForType() {
        val internalFilesDir = StorageManager.getFilesDirectoryForType(context, StorageLocationType.INTERNAL)
        assertNotNull(internalFilesDir)
        assertTrue(internalFilesDir.exists())
        assertEquals("Telegram", internalFilesDir.name)

        val sdFilesDir = StorageManager.getFilesDirectoryForType(context, StorageLocationType.SD_CARD)
        assertNotNull(sdFilesDir)
        assertTrue(sdFilesDir.exists())
        assertEquals("Telegram", sdFilesDir.name)
    }

    @Test
    fun testSetSelectedStorageTypeWithTelegramManagerDelegation() {
        val telegramManager = org.mockito.Mockito.mock(com.teleflip.app.telegram.TelegramManager::class.java)
        val onComplete: (Boolean, String) -> Unit = { _, _ -> }
        val result =
            StorageManager.setSelectedStorageType(
                context = context,
                type = StorageLocationType.INTERNAL,
                telegramManager = telegramManager,
                onComplete = onComplete,
            )
        assertTrue(result)
        assertEquals(StorageLocationType.INTERNAL, StorageManager.getSelectedStorageType(context))
        org.mockito.Mockito.verify(telegramManager).switchStorageLocation(StorageLocationType.INTERNAL, onComplete)
    }

    @Test
    fun testCacheExpirationAfterTtl() {
        var currentTime = 1_000_000L
        StorageManager.timeProvider = { currentTime }

        val initialAvailable = StorageManager.isSdCardAvailable(context)

        // Advance time by 5 seconds (within 15s TTL)
        currentTime += 5_000L
        assertEquals(initialAvailable, StorageManager.isSdCardAvailable(context))

        // Advance time past 15s TTL (20 seconds total)
        currentTime += 15_000L
        assertEquals(initialAvailable, StorageManager.isSdCardAvailable(context))
    }

    @Test
    fun testExplicitInvalidateCache() {
        val initialAvailable = StorageManager.isSdCardAvailable(context)
        StorageManager.invalidateCache()
        assertEquals(initialAvailable, StorageManager.isSdCardAvailable(context))
    }

    @Test
    fun testForceRefresh() {
        val dir = StorageManager.detectSdCardDirectory(context, forceRefresh = true)
        val available = StorageManager.isSdCardAvailable(context, forceRefresh = true)
        if (dir != null) {
            assertTrue(available)
        }
    }

    @Test
    fun testFormatStorageSize() {
        assertEquals("1.5 GB", StorageManager.formatStorageSize(1610612736L))
        assertEquals("500.0 MB", StorageManager.formatStorageSize(524288000L))
        assertEquals("100 KB", StorageManager.formatStorageSize(102400L))
    }

    @Test
    fun testGetStorageOptionsAlwaysIncludesInternal() =
        runTest {
            val options = StorageManager.getStorageOptions(context)
            assertTrue(options.isNotEmpty())
            val internalOpt = options.find { it.type == StorageLocationType.INTERNAL }
            assertNotNull(internalOpt)
            assertTrue(internalOpt!!.isAvailable)
            assertFalse(internalOpt.isRemovable)
        }

    @Test
    fun testGetStorageOptionsRunsOffCallingThreadOnIoDispatcher() =
        runBlocking {
            val callingThread = Thread.currentThread().name
            val scanThread = AtomicReference<String?>()
            StorageManager.timeProvider = {
                scanThread.compareAndSet(null, Thread.currentThread().name)
                System.currentTimeMillis()
            }

            val options = StorageManager.getStorageOptions(context)
            assertTrue(options.isNotEmpty())
            assertNotNull(scanThread.get())
            assertNotEquals(callingThread, scanThread.get())
        }

    @Test
    fun testGetStorageOptionsRespectsCustomDispatcherAndPreservesTtlCache() =
        runBlocking {
            var currentTime = 2_000_000L
            var timeCalls = 0
            StorageManager.timeProvider = {
                timeCalls++
                currentTime
            }
            val executor =
                Executors.newSingleThreadExecutor { runnable ->
                    Thread(runnable, "test-storage-io")
                }
            val dispatcher = executor.asCoroutineDispatcher()
            try {
                val first = StorageManager.getStorageOptions(context, dispatcher)
                val callsAfterFirst = timeCalls
                assertTrue(first.isNotEmpty())

                // Within 15s TTL: cache hit only checks age once without refreshing
                currentTime += 5_000L
                val second = StorageManager.getStorageOptions(context, dispatcher)
                assertEquals(first.size, second.size)
                assertEquals(callsAfterFirst + 1, timeCalls)

                // Past 15s TTL: cache expires and refreshes
                currentTime += StorageManager.DEFAULT_CACHE_TTL_MS
                val third = StorageManager.getStorageOptions(context, dispatcher)
                assertEquals(first.size, third.size)
                assertTrue(timeCalls > callsAfterFirst + 2)
            } finally {
                dispatcher.close()
                executor.shutdownNow()
            }
        }

    @Test
    fun testDefaultStorageLocationPrefersSdCardWhenAvailable() {
        val selected = StorageManager.getSelectedStorageType(context)
        val expected = if (StorageManager.isSdCardAvailable(context)) StorageLocationType.SD_CARD else StorageLocationType.INTERNAL
        assertEquals(expected, selected)
        val filesDir = StorageManager.getFilesDirectory(context)
        assertNotNull(filesDir)
        assertTrue(filesDir.exists())
        assertTrue(filesDir.name == "Telegram")
    }

    @Test
    fun testKeepMediaDurationGetAndSet() {
        assertEquals(KeepMediaDuration.FOREVER, StorageManager.getKeepMediaDuration(context))

        StorageManager.setKeepMediaDuration(context, KeepMediaDuration.WEEK_1)
        assertEquals(KeepMediaDuration.WEEK_1, StorageManager.getKeepMediaDuration(context))
        assertEquals(7, StorageManager.getKeepMediaDuration(context).days)

        StorageManager.setKeepMediaDuration(context, KeepMediaDuration.DAYS_3)
        assertEquals(KeepMediaDuration.DAYS_3, StorageManager.getKeepMediaDuration(context))
        assertEquals(3, StorageManager.getKeepMediaDuration(context).days)
    }

    @Test
    fun testDownloadDirectoryIsPublicDownloadsNotAppPrivate() {
        // Joe-reported 1.0.7 bug (j): downloads must land in the phone's
        // real public Downloads folder, not the app-private files dir
        // (which dies with the app). With internal storage selected the
        // folder is the public Downloads folder itself (Joe,
        // Dec 12, 2026: no TeleFlip subfolder) — never the legacy
        // <getExternalFilesDir>/Download/TeleFlip_Downloads.
        StorageManager.setSelectedStorageType(context, StorageLocationType.INTERNAL)
        val downloadDir = StorageManager.getDownloadDirectory(context)
        assertEquals("Download", downloadDir.name)
        assertFalse(downloadDir.absolutePath.contains("Android/data"))
        val legacyDir =
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "TeleFlip_Downloads") }
        assertNotNull(legacyDir)
        assertNotEquals(legacyDir, downloadDir)
    }

    @Test
    fun testSaveToDownloadsGetAndSet() {
        assertFalse(StorageManager.isSaveToDownloadsEnabled(context))

        StorageManager.setSaveToDownloadsEnabled(context, true)
        assertTrue(StorageManager.isSaveToDownloadsEnabled(context))

        val downloadDir = StorageManager.getDownloadDirectory(context)
        assertNotNull(downloadDir)
        assertTrue(downloadDir.exists())
    }

    @Test
    fun testGetCacheDirectoryReturnsExistingDir() {
        val dir = StorageManager.getCacheDirectory(context)
        assertNotNull(dir)
        assertTrue(dir.exists())
        assertTrue(dir.isDirectory)
    }

    @Test
    fun testGetCacheDirectoryInternalStaysInternal() {
        StorageManager.setSelectedStorageType(context, StorageLocationType.INTERNAL)
        assertEquals(StorageLocationType.INTERNAL, StorageManager.getSelectedStorageType(context))
        assertEquals(context.cacheDir, StorageManager.getCacheDirectory(context))
    }

    @Test
    fun testGetCacheDirectoryFallsBackToInternalWithoutSdCard() {
        // Pref says SD but no SD card is present under Robolectric: the
        // cache must fall back to the internal cacheDir, never crash.
        context
            .getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("pref_storage_location", "sd_card")
            .apply()
        StorageManager.invalidateCache()
        assertEquals(StorageLocationType.INTERNAL, StorageManager.getSelectedStorageType(context))
        assertEquals(context.cacheDir, StorageManager.getCacheDirectory(context))
    }

    @Test
    fun testGetCacheSubdirectoryCreatesAndIsIdempotent() {
        val first = StorageManager.getCacheSubdirectory(context, "tts")
        assertTrue(first.exists())
        assertTrue(first.isDirectory)
        val second = StorageManager.getCacheSubdirectory(context, "tts")
        assertEquals(first, second)
    }

    @Test
    fun testMigrateInternalCacheToMovesSeededFiles() {
        val internal = context.cacheDir
        val seedDir = File(internal, "tts")
        seedDir.mkdirs()
        val seed = File(seedDir, "seed.wav")
        seed.writeText("seed")
        val target = File(internal, "migration_target_${System.currentTimeMillis()}")
        try {
            val moved = migrateInternalCacheTo(internal, target)
            assertTrue(moved >= 1)
            assertTrue(File(target, "tts/seed.wav").exists())
            assertFalse(seed.exists())
        } finally {
            target.deleteRecursively()
            seedDir.deleteRecursively()
        }
    }

    @Test
    fun testExpiredSdCardCacheReturnsStaleImmediatelyAndRefreshesAsynchronously() {
        var nowMs = 50_000L
        StorageManager.timeProvider = { nowMs }

        val fakeSdDir1 = File(context.cacheDir, "fake_sd_1_${System.nanoTime()}").apply { mkdirs() }
        val fakeSdDir2 = File(context.cacheDir, "fake_sd_2_${System.nanoTime()}").apply { mkdirs() }
        val originalDetector = StorageManager.sdCardDetector
        val detectCalls = AtomicInteger(0)
        val asyncStarted = CountDownLatch(1)
        val allowAsyncFinish = CountDownLatch(1)
        val refreshDone = CountDownLatch(1)
        val asyncThreadName = AtomicReference<String?>()
        val callingThreadName = Thread.currentThread().name

        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-sd-refresh-io") }
        val dispatcher = executor.asCoroutineDispatcher()
        StorageManager.sdRefreshDispatcher = dispatcher
        StorageManager.sdCardDetector = {
            val call = detectCalls.incrementAndGet()
            if (call == 1) {
                fakeSdDir1
            } else {
                asyncThreadName.set(Thread.currentThread().name)
                asyncStarted.countDown()
                allowAsyncFinish.await(5, TimeUnit.SECONDS)
                refreshDone.countDown()
                fakeSdDir2
            }
        }

        try {
            // Cold populate
            assertEquals(fakeSdDir1, StorageManager.detectSdCardDirectory(context, forceRefresh = false))
            assertEquals(1, detectCalls.get())

            // Expire TTL
            nowMs += StorageManager.DEFAULT_CACHE_TTL_MS + 1_000L

            // Must return stale fakeSdDir1 without blocking on the second
            // detection: it cannot finish until allowAsyncFinish counts
            // down below, so returning at all proves the read did not
            // wait for it (a wall-clock bound flakes under CI load).
            val staleDir = StorageManager.detectSdCardDirectory(context, forceRefresh = false)
            val staleAvailable = StorageManager.isSdCardAvailable(context, forceRefresh = false)

            assertEquals(fakeSdDir1, staleDir)
            assertTrue(staleAvailable)
            assertEquals("Refresh finished before it was allowed to", 1L, refreshDone.count)

            // Wait for deduplicated background refresh to start and finish
            assertTrue("Async refresh did not start", asyncStarted.await(5, TimeUnit.SECONDS))
            assertEquals("Only one deduplicated refresh should run", 2, detectCalls.get())
            assertNotEquals(callingThreadName, asyncThreadName.get())

            allowAsyncFinish.countDown()
            assertTrue("Async refresh did not finish", refreshDone.await(5, TimeUnit.SECONDS))

            // Wait briefly for sdCardCache publication
            val deadline = System.currentTimeMillis() + 2_000L
            while (StorageManager.detectSdCardDirectory(context, forceRefresh = false) != fakeSdDir2 &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(10L)
            }
            assertEquals(fakeSdDir2, StorageManager.detectSdCardDirectory(context, forceRefresh = false))
        } finally {
            allowAsyncFinish.countDown()
            StorageManager.sdCardDetector = originalDetector
            dispatcher.close()
            executor.shutdownNow()
            fakeSdDir1.deleteRecursively()
            fakeSdDir2.deleteRecursively()
        }
    }

    @Test
    fun testDetectorSwapInvalidatesFreshNullCache() {
        // Regression (CI #3274): a fresh null published under
        // the previous detector/clock (a delayed warm refresh
        // landing after setUp) was served to the next reader
        // even after the detector was swapped, so cold populate
        // read null instead of the new detector's directory.
        // Swapping the detector must drop the entry outright;
        // no explicit invalidateCache() here on purpose.
        val nowMs = 60_000L
        StorageManager.timeProvider = { nowMs }
        val fakeSdDir = File(context.cacheDir, "fake_sd_swap_${System.nanoTime()}").apply { mkdirs() }
        try {
            StorageManager.sdCardDetector = { null }
            assertEquals(null, StorageManager.detectSdCardDirectory(context, forceRefresh = false))
            StorageManager.sdCardDetector = { fakeSdDir }
            assertEquals(fakeSdDir, StorageManager.detectSdCardDirectory(context, forceRefresh = false))
        } finally {
            fakeSdDir.deleteRecursively()
        }
    }

    @Test
    fun testFutureStampedSdCardCacheRedetectsSynchronously() {
        // Regression (CI #2417): a cache entry stamped ahead of
        // the current clock has negative age and was served as
        // stale, so a stale null hid a present card until the
        // background refresh landed. It must re-detect now.
        var nowMs = 500_000L
        StorageManager.timeProvider = { nowMs }
        val fakeSdDir = File(context.cacheDir, "fake_sd_future_${System.nanoTime()}").apply { mkdirs() }
        val detectCalls = AtomicInteger(0)
        StorageManager.sdCardDetector = {
            if (detectCalls.incrementAndGet() == 1) null else fakeSdDir
        }
        try {
            StorageManager.invalidateCache()
            assertEquals(null, StorageManager.detectSdCardDirectory(context, forceRefresh = false))
            // Clock moves backwards past the entry's stamp.
            nowMs = 50_000L
            assertEquals(fakeSdDir, StorageManager.detectSdCardDirectory(context, forceRefresh = false))
            assertEquals(2, detectCalls.get())
        } finally {
            fakeSdDir.deleteRecursively()
        }
    }

    @Test
    fun testGetFilesDirectoryForTypeCachesVerifiedDirectory() {
        val dir1 = StorageManager.getFilesDirectoryForType(context, StorageLocationType.INTERNAL)
        assertTrue(dir1.exists())

        // Remove directory without invalidating cache; cached lookup must not re-run mkdirs()
        assertTrue(dir1.delete())
        val dir2 = StorageManager.getFilesDirectoryForType(context, StorageLocationType.INTERNAL)
        assertEquals(dir1, dir2)
        assertFalse("Cached directory lookup should not call mkdirs() again", dir2.exists())

        // After invalidateCache(), directory is verified and re-created
        StorageManager.invalidateCache()
        val dir3 = StorageManager.getFilesDirectoryForType(context, StorageLocationType.INTERNAL)
        assertEquals(dir1, dir3)
        assertTrue(dir3.exists())
    }

    @Test
    fun explicitSdSelectionSurvivesUnavailableCardWithoutPrivateDownloadFallback() {
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit()
            .putString("pref_storage_location", "sd_card").commit()
        StorageManager.sdCardDetector = { null }
        StorageManager.invalidateCache()
        assertEquals(StorageLocationType.SD_CARD, StorageManager.getRequestedStorageType(context))
        assertEquals(StorageLocationType.INTERNAL, StorageManager.getSelectedStorageType(context))
        assertTrue(StorageManager.isSelectedSdUnavailable(context))
        assertFalse(StorageManager.canWriteChatCache(context))
        assertTrue(runCatching { StorageManager.getDownloadDirectory(context) }.exceptionOrNull() is java.io.IOException)
        StorageManager.invalidateCache()
        assertEquals(StorageLocationType.SD_CARD, StorageManager.getRequestedStorageType(context))
    }

    @Test
    fun selectedSdPublicDirectoryAndTdlibFilesResolveToSameVolume() {
        val root = File(context.cacheDir, "test-removable").apply { mkdirs() }
        val sdFiles = File(root, "Android/data/com.teleflip.app/files").apply { mkdirs() }
        val db =
            File(context.filesDir, "tdlib_storage_test/session.db").apply {
                parentFile?.mkdirs()
                writeText("test-session-sentinel")
            }
        StorageManager.sdCardDetector = { sdFiles }
        StorageManager.invalidateCache()
        assertTrue(StorageManager.setSelectedStorageType(context, StorageLocationType.SD_CARD))
        assertEquals(File(root, "Download"), StorageManager.getDownloadDirectory(context))
        assertTrue(StorageManager.getFilesDirectory(context).absolutePath.startsWith(sdFiles.absolutePath + "/"))
        assertFalse(StorageManager.getDownloadDirectory(context).absolutePath.contains("Android/data"))
        assertEquals(File(sdFiles.parentFile, "cache"), StorageManager.getCacheDirectory(context))
        assertTrue(StorageManager.canWriteChatCache(context))
        assertFalse(StorageManager.canWriteChatCache(context, context.cacheDir))
        StorageManager.rememberTdMediaDirectory(File(context.filesDir, "old-phone-media"))
        assertTrue(StorageManager.isTdMediaStorageBlocked(context))
        StorageManager.rememberTdMediaDirectory(StorageManager.getFilesDirectory(context))
        assertFalse(StorageManager.isTdMediaStorageBlocked(context))
        assertEquals("test-session-sentinel", db.readText())
        assertTrue(db.absolutePath.startsWith(context.filesDir.absolutePath + "/"))
        db.parentFile?.deleteRecursively()
    }
}
