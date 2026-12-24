package com.teleflip.app.ui

import android.Manifest
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ForwardSaveDialogsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var fakeMediaProvider: FakeMediaStoreProvider
    private val originalSdDetector = StorageManager.sdCardDetector

    @Before
    fun setUp() {
        StorageManager.sdCardDetector = { null }
        StorageManager.invalidateCache()
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        fakeMediaProvider = FakeMediaStoreProvider(tempFolder.newFolder("mediastore_out"), activity.contentResolver)
        ShadowContentResolver.registerProviderInternal("media", fakeMediaProvider)
        telegramManager = mock(TelegramManager::class.java)
    }

    @After
    fun tearDown() {
        if (!activity.isDestroyed) {
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
        StorageManager.sdCardDetector = originalSdDetector
        StorageManager.invalidateCache()
    }

    @Test
    @Config(sdk = [29])
    fun saveMessageToDevice_api29MediaStore_offloadsCopyToIoDispatcher() {
        val sourceFile = tempFolder.newFile("sample_photo.jpg")
        val payload = ByteArray(16 * 1024) { (it % 251).toByte() }
        sourceFile.writeBytes(payload)

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)
        val msg = photoMessage(id = 101L, chatId = 7L, path = sourceFile.absolutePath)

        dialogs.saveMessageToDevice(msg)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("MediaStore insert must not run synchronously on the main thread", 0, fakeMediaProvider.insertCount)
        assertTrue("Toast must not be emitted before IO completes", notifications.isEmpty())

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, fakeMediaProvider.insertCount)
        assertEquals(1, fakeMediaProvider.updateCount)
        val written = fakeMediaProvider.lastWrittenFile
        assertNotNull(written)
        assertArrayEquals(payload, written!!.readBytes())
        assertEquals(1, notifications.size)
        assertFalse(notifications[0].second)
        assertTrue(notifications[0].first.contains("Saved to Pictures/TeleFlip/TeleFlip_101.jpg"))
    }

    @Test
    @Config(sdk = [29])
    fun saveMessageToDevice_api29MediaStoreTextNote_capturesChatTitleOnMainAndOffloadsWrite() {
        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        var activeTitleReadCount = 0
        val dialogs =
            createDialogs(
                ioDispatcher = ioDispatcher,
                notifications = notifications,
                activeChatTitleProvider = {
                    activeTitleReadCount += 1
                    "Family Chat"
                },
            )
        val msg =
            MessageModel(
                id = 202L,
                chatId = 9L,
                senderName = "Alice",
                text = "Remember to buy milk",
                time = "10:15",
                isOutbound = false,
                mediaType = MediaType.NONE,
            )

        dialogs.saveMessageToDevice(msg)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("activeChatTitle should be captured on the main thread before IO", 1, activeTitleReadCount)
        assertEquals("MediaStore writeText must not run on the main thread", 0, fakeMediaProvider.insertCount)
        assertTrue(notifications.isEmpty())

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, fakeMediaProvider.insertCount)
        val content = fakeMediaProvider.lastWrittenFile?.readText() ?: ""
        assertTrue(content.contains("Chat: Family Chat"))
        assertTrue(content.contains("Sender: Alice"))
        assertTrue(content.contains("Remember to buy milk"))
        assertEquals(1, notifications.size)
        assertFalse(notifications[0].second)
        assertTrue(notifications[0].first.contains("TeleFlip_Note_202.txt"))
    }

    @Test
    @Config(sdk = [28])
    fun saveMessageToDevice_legacyApi28_offloadsCopyToIoDispatcher() {
        shadowOf(activity.application).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val sourceFile = tempFolder.newFile("legacy_photo.jpg")
        val payload = "legacy-photo-bytes".toByteArray()
        sourceFile.writeBytes(payload)

        val expectedDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "TeleFlip")
        val expectedDest = File(expectedDir, "TeleFlip_303.jpg")
        if (expectedDest.exists()) expectedDest.delete()

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)
        val msg = photoMessage(id = 303L, chatId = 11L, path = sourceFile.absolutePath)

        dialogs.saveMessageToDevice(msg)
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Legacy file copy must not run synchronously on the main thread", expectedDest.exists())
        assertTrue(notifications.isEmpty())

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Expected legacy destination file to exist after IO completes", expectedDest.exists())
        assertArrayEquals(payload, expectedDest.readBytes())
        assertEquals(1, notifications.size)
        assertFalse(notifications[0].second)
        assertTrue(notifications[0].first.contains("TeleFlip_303.jpg"))
    }

    @Test
    @Config(sdk = [27])
    fun saveMessageToDevice_sdCardStorage_offloadsCopyToIoDispatcher() {
        val sdRoot = tempFolder.newFolder("AB12-CD34")
        val sdAppFiles = File(sdRoot, "Android/data/com.teleflip.app/files").apply { mkdirs() }
        StorageManager.sdCardDetector = { sdAppFiles }
        activity.getSharedPreferences("teleflip_prefs", android.content.Context.MODE_PRIVATE)
            .edit().putString("pref_storage_location", "sd_card").commit()
        StorageManager.invalidateCache()

        val sourceFile = tempFolder.newFile("sd_photo.jpg")
        val payload = "sdcard-photo-bytes".toByteArray()
        sourceFile.writeBytes(payload)

        val expectedDir = File(sdRoot, "Download").apply { mkdirs() }
        assertEquals(expectedDir.canonicalFile, StorageManager.getDownloadDirectory(activity).canonicalFile)
        val expectedDest = File(expectedDir, "TeleFlip_404.jpg")
        if (expectedDest.exists()) expectedDest.delete()

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)
        val msg = photoMessage(id = 404L, chatId = 12L, path = sourceFile.absolutePath)

        dialogs.saveMessageToDevice(msg)
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("SD card copy must not run synchronously on the main thread", expectedDest.exists())
        assertTrue(notifications.isEmpty())

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Expected SD card destination file to exist after IO completes", expectedDest.exists())
        assertArrayEquals(payload, expectedDest.readBytes())
        assertEquals(0, fakeMediaProvider.insertCount)
        assertEquals(1, notifications.size)
        assertFalse(notifications[0].second)
        assertTrue(notifications[0].first.contains("TeleFlip_404.jpg"))
    }

    @Test
    @Config(sdk = [27])
    fun unavailableExplicitSdSelectionFailsVisiblyWithoutInternalCopy() {
        activity.getSharedPreferences("teleflip_prefs", android.content.Context.MODE_PRIVATE)
            .edit().putString("pref_storage_location", "sd_card").commit()
        StorageManager.sdCardDetector = { null }
        StorageManager.invalidateCache()
        val sourceFile = tempFolder.newFile("missing_sd.jpg").apply { writeText("existing") }
        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)
        dialogs.saveMessageToDevice(photoMessage(id = 405L, chatId = 12L, path = sourceFile.absolutePath))
        shadowOf(Looper.getMainLooper()).idle()
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("existing", sourceFile.readText())
        assertEquals(0, fakeMediaProvider.insertCount)
        assertEquals(1, notifications.size)
        assertTrue(notifications.first().second)
        assertTrue(notifications.first().first.contains("SD Downloads"))
        val privateDownloads = activity.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
        assertFalse(File(privateDownloads, "TeleFlip_Downloads/TeleFlip_405.jpg").exists())
    }

    @Test
    @Config(sdk = [29])
    fun saveMessageToDevice_duplicateInFlightSave_isIgnoredUntilCompletion() {
        val sourceFile = tempFolder.newFile("dup_photo.jpg")
        sourceFile.writeBytes("duplicate-test".toByteArray())

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)
        val msg = photoMessage(id = 505L, chatId = 15L, path = sourceFile.absolutePath)

        dialogs.saveMessageToDevice(msg)
        dialogs.saveMessageToDevice(msg)
        shadowOf(Looper.getMainLooper()).idle()

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Duplicate in-flight save must be ignored", 1, fakeMediaProvider.insertCount)
        assertEquals(1, notifications.size)

        // After completion, saving the same message again is allowed.
        dialogs.saveMessageToDevice(msg)
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(2, fakeMediaProvider.insertCount)
        assertEquals(2, notifications.size)
    }

    @Test
    @Config(sdk = [29])
    fun saveMessageToDevice_finishingActivity_skipsToastAfterIoCompletes() {
        val sourceFile = tempFolder.newFile("finishing_photo.jpg")
        sourceFile.writeBytes("finishing-test".toByteArray())

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)
        val msg = photoMessage(id = 606L, chatId = 16L, path = sourceFile.absolutePath)

        dialogs.saveMessageToDevice(msg)
        activity.finish()

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Finishing activity should not deliver save toast", notifications.isEmpty())
    }

    @Test
    @Config(sdk = [29])
    fun saveMessageToDevice_destroyedActivity_cancelsCleanlyWithoutErrorToast() {
        val sourceFile = tempFolder.newFile("destroyed_photo.jpg")
        sourceFile.writeBytes("destroyed-test".toByteArray())

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)
        val msg = photoMessage(id = 707L, chatId = 17L, path = sourceFile.absolutePath)

        dialogs.saveMessageToDevice(msg)
        controller.pause().stop().destroy()

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Destroyed activity should cancel queued IO work", 0, fakeMediaProvider.insertCount)
        assertTrue("Cancellation must not emit an error toast", notifications.isEmpty())
    }

    @Test
    @Config(sdk = [29])
    fun saveMessageToDevice_missingLocalFileWithFileId_triggersDownloadThenSaves() {
        val downloadedFile = tempFolder.newFile("downloaded_photo.jpg")
        val payload = "downloaded-bytes".toByteArray()
        downloadedFile.writeBytes(payload)

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        var downloadRequests = 0
        val dialogs =
            ForwardSaveDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { text, isError -> notifications.add(text to isError) },
                host =
                    object : ForwardSaveHost {
                        override fun showChatPickerDialog(
                            title: String,
                            chats: List<ChatModel>,
                            onChatChosen: (ChatModel) -> Unit,
                            onCancel: (() -> Unit)?,
                            rowLabel: (ChatModel) -> String,
                        ) = Unit

                        override fun withDownloadedMedia(
                            msg: MessageModel,
                            onReady: (MessageModel) -> Unit,
                        ) {
                            downloadRequests += 1
                            onReady(msg.copy(mediaFilePath = downloadedFile.absolutePath))
                        }

                        override fun activeChatTitle(): String = "Test Chat"
                    },
                ioDispatcher = ioDispatcher,
            )

        val missingPath = File(tempFolder.root, "not_yet_downloaded.jpg").absolutePath
        val msg =
            photoMessage(id = 750L, chatId = 19L, path = missingPath).copy(mediaFileId = 42)

        dialogs.saveMessageToDevice(msg)
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, downloadRequests)
        assertEquals(1, fakeMediaProvider.insertCount)
        assertArrayEquals(payload, fakeMediaProvider.lastWrittenFile?.readBytes())
        assertEquals(1, notifications.size)
        assertFalse(notifications[0].second)
    }

    @Test
    @Config(sdk = [29])
    fun saveMessageToDevice_multiMegabyteFixture_returnsImmediatelyWithoutMainThreadCopy() {
        val fixtureBytes = ByteArray(MULTI_MB_FIXTURE_BYTES) { (it % 251).toByte() }
        val sourceFile = tempFolder.newFile("large_video.mp4")
        sourceFile.writeBytes(fixtureBytes)

        val ioDispatcher = StandardTestDispatcher()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createDialogs(ioDispatcher, notifications)

        // Warm up lifecycleScope and coroutine dispatch machinery so timings reflect steady-state work.
        val warmupMsg =
            MessageModel(
                id = 807L,
                chatId = 18L,
                senderName = "Bob",
                text = "",
                time = "10:59",
                isOutbound = false,
                mediaType = MediaType.NONE,
            )
        dialogs.saveMessageToDevice(warmupMsg)
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        notifications.clear()

        // Baseline: synchronous copy on the calling thread scales with file size.
        val baselineDest = File(tempFolder.root, "baseline_copy.mp4")
        val baselineStartNs = System.nanoTime()
        sourceFile.copyTo(baselineDest, overwrite = true)
        val baselineCopyMs = (System.nanoTime() - baselineStartNs) / 1_000_000.0

        val msg =
            MessageModel(
                id = 808L,
                chatId = 18L,
                senderName = "Bob",
                text = "",
                time = "11:00",
                isOutbound = false,
                mediaType = MediaType.VIDEO,
                mediaFilePath = sourceFile.absolutePath,
            )

        // Post-fix: main-thread call only dispatches coroutine work and returns immediately.
        val dispatchStartNs = System.nanoTime()
        dialogs.saveMessageToDevice(msg)
        val mainThreadCallMs = (System.nanoTime() - dispatchStartNs) / 1_000_000.0

        assertEquals("No MediaStore copy should happen on the main thread", 0, fakeMediaProvider.insertCount)
        assertTrue(notifications.isEmpty())
        println(
            "ForwardSaveDialogs 8MB save benchmark: baselineSyncCopyMs=%.2f, postFixMainThreadCallMs=%.2f"
                .format(baselineCopyMs, mainThreadCallMs),
        )

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, fakeMediaProvider.insertCount)
        assertEquals(MULTI_MB_FIXTURE_BYTES.toLong(), fakeMediaProvider.lastWrittenFile?.length())
        assertEquals(1, notifications.size)
        assertFalse(notifications[0].second)
    }

    private fun createDialogs(
        ioDispatcher: TestDispatcher,
        notifications: MutableList<Pair<String, Boolean>>,
        activeChatTitleProvider: () -> String = { "Test Chat" },
    ): ForwardSaveDialogs =
        ForwardSaveDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = { text, isError -> notifications.add(text to isError) },
            host =
                object : ForwardSaveHost {
                    override fun showChatPickerDialog(
                        title: String,
                        chats: List<ChatModel>,
                        onChatChosen: (ChatModel) -> Unit,
                        onCancel: (() -> Unit)?,
                        rowLabel: (ChatModel) -> String,
                    ) = Unit

                    override fun withDownloadedMedia(
                        msg: MessageModel,
                        onReady: (MessageModel) -> Unit,
                    ) = Unit

                    override fun activeChatTitle(): String = activeChatTitleProvider()
                },
            ioDispatcher = ioDispatcher,
        )

    private fun photoMessage(
        id: Long,
        chatId: Long,
        path: String,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Sender",
            text = "",
            time = "12:00",
            isOutbound = false,
            mediaType = MediaType.PHOTO,
            mediaFilePath = path,
        )

    private class FakeMediaStoreProvider(
        private val outDir: File,
        private val contentResolver: ContentResolver,
    ) : ContentProvider() {
        var insertCount = 0
        var updateCount = 0
        var lastWrittenFile: File? = null

        override fun onCreate(): Boolean = true

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri {
            insertCount += 1
            val displayName = values?.getAsString("_display_name") ?: "item_$insertCount"
            val targetFile = File(outDir, "${insertCount}_$displayName")
            val insertedUri = Uri.parse("content://media/external/file/$insertCount")
            shadowOf(contentResolver).registerOutputStream(insertedUri, FileOutputStream(targetFile))
            lastWrittenFile = targetFile
            return insertedUri
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            updateCount += 1
            return 1
        }

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 1

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String? = null
    }

    private companion object {
        const val MULTI_MB_FIXTURE_BYTES = 8 * 1024 * 1024
    }
}
