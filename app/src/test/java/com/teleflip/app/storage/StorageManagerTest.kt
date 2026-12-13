package com.teleflip.app.storage

import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class StorageManagerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageManager.invalidateCache()
        StorageManager.timeProvider = System::currentTimeMillis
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
    fun testAutoDownloadModeGetAndSet() {
        assertEquals(AutoDownloadMode.WIFI_ONLY, StorageManager.getAutoDownloadMode(context))

        StorageManager.setAutoDownloadMode(context, AutoDownloadMode.ALWAYS)
        assertEquals(AutoDownloadMode.ALWAYS, StorageManager.getAutoDownloadMode(context))
        assertTrue(StorageManager.shouldAutoDownloadMedia(context))

        StorageManager.setAutoDownloadMode(context, AutoDownloadMode.NEVER)
        assertEquals(AutoDownloadMode.NEVER, StorageManager.getAutoDownloadMode(context))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context))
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
    fun testCopyMediaFiles() {
        val srcDir = File(context.cacheDir, "test_src_${System.currentTimeMillis()}")
        val dstDir = File(context.cacheDir, "test_dst_${System.currentTimeMillis()}")
        srcDir.mkdirs()
        dstDir.mkdirs()

        val sampleFile = File(srcDir, "sample.txt")
        sampleFile.writeText("TeleFlip media copy test")

        val copiedCount = StorageManager.copyMediaFiles(srcDir, dstDir)
        assertEquals(1, copiedCount)
        val destFile = File(dstDir, "sample.txt")
        assertTrue(destFile.exists())
        assertEquals("TeleFlip media copy test", destFile.readText())

        srcDir.deleteRecursively()
        dstDir.deleteRecursively()
    }
}
