package com.teleflip.app.storage

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import androidx.activity.result.ActivityResult
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.ChatExportDialog
import com.teleflip.app.ui.McpMessageAssistDialogs
import com.teleflip.app.ui.MediaViewerDialog
import com.teleflip.app.ui.PickerResultHandlers
import com.teleflip.app.ui.PickerResultHost
import com.teleflip.app.ui.ReadAloudDialogs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MainThreadIoOffloadTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        StorageManager.invalidateCache()
        StorageManager.sdRefreshDispatcher = Dispatchers.IO
        FallbackMediaResolver.clearResolvedPathCache()
        FallbackMediaResolver.ioDispatcher = Dispatchers.IO
        FallbackMediaResolver.onResolvePathInvoked = null
        ProxyStorage.clearCache()
        McpStorage.clearCache()
    }

    @After
    fun tearDown() {
        StorageManager.sdRefreshDispatcher = Dispatchers.IO
        StorageManager.invalidateCache()
        FallbackMediaResolver.ioDispatcher = Dispatchers.IO
        FallbackMediaResolver.onResolvePathInvoked = null
        FallbackMediaResolver.clearResolvedPathCache()
        ProxyStorage.clearCache()
        McpStorage.clearCache()
    }

    @Test
    fun teleFlipAppDefersGetCacheDirectoryIntoLazyDiskCacheLambda() {
        val candidates =
            listOf(
                File("app/src/main/java/com/teleflip/app/TeleFlipApp.kt"),
                File("src/main/java/com/teleflip/app/TeleFlipApp.kt"),
            )
        val sourceFile = candidates.firstOrNull { it.isFile }
        assertNotNull("Expected TeleFlipApp.kt source file", sourceFile)
        val source = sourceFile!!.readText()
        val diskCacheIdx = source.indexOf(".diskCache {")
        val getCacheDirIdx = source.indexOf("StorageManager.getCacheDirectory(")
        assertTrue("Expected .diskCache { lambda in TeleFlipApp.kt", diskCacheIdx >= 0)
        assertTrue("Expected StorageManager.getCacheDirectory inside .diskCache lambda", getCacheDirIdx > diskCacheIdx)
    }

    @Test
    fun storageManagerGetCacheDirectoryLeavesExistingCacheAndUsesSelectedSdDirectory() {
        val fakeSdRoot = Files.createTempDirectory("fake-sd-cache").toFile()
        val fakeSdFiles = File(fakeSdRoot, "files").apply { mkdirs() }
        val originalDetector = StorageManager.sdCardDetector
        val seed = File(context.cacheDir, "old-cache-seed").apply { writeText("retain") }
        StorageManager.sdCardDetector = { fakeSdFiles }
        StorageManager.invalidateCache()
        try {
            assertTrue(StorageManager.setSelectedStorageType(context, StorageLocationType.SD_CARD))
            val expectedSdCache = File(fakeSdRoot, "cache")
            assertEquals(expectedSdCache, StorageManager.getCacheDirectory(context))
            assertEquals(expectedSdCache, StorageManager.getCacheDirectory(context))
            assertEquals("retain", seed.readText())
            assertTrue(!File(expectedSdCache, seed.name).exists())
        } finally {
            StorageManager.sdCardDetector = originalDetector
            StorageManager.setSelectedStorageType(context, StorageLocationType.INTERNAL)
            seed.delete()
            fakeSdRoot.deleteRecursively()
        }
    }

    @Test
    fun storageManagerWarmCacheAsyncWarmsSdAndChatCacheOffCallingThread() {
        val originalDetector = StorageManager.sdCardDetector
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-warm-cache-io") }
        val dispatcher = executor.asCoroutineDispatcher()
        val sdWarmLatch = CountDownLatch(1)
        val chatCacheWarmLatch = CountDownLatch(1)
        val sdThread = AtomicReference<String?>()
        val chatCacheThread = AtomicReference<String?>()
        val callingThread = Thread.currentThread().name

        StorageManager.sdRefreshDispatcher = dispatcher
        StorageManager.sdCardDetector = {
            sdThread.set(Thread.currentThread().name)
            sdWarmLatch.countDown()
            null
        }

        try {
            StorageManager.warmCacheAsync(
                context = context,
                warmConfigs = true,
                warmChatCacheMaxBytes = {
                    chatCacheThread.set(Thread.currentThread().name)
                    chatCacheWarmLatch.countDown()
                    ChatCacheLimits.DEFAULT_MAX_BYTES
                },
            )

            assertTrue("SD warm did not run", sdWarmLatch.await(5, TimeUnit.SECONDS))
            assertTrue("Chat cache warm did not run", chatCacheWarmLatch.await(5, TimeUnit.SECONDS))
            assertTrue(sdThread.get()?.startsWith("test-warm-cache-io") == true)
            assertTrue(chatCacheThread.get()?.startsWith("test-warm-cache-io") == true)
            assertNotEquals(callingThread, sdThread.get())
            assertNotEquals(callingThread, chatCacheThread.get())
        } finally {
            StorageManager.sdCardDetector = originalDetector
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun chatCacheStoreGetMaxBytesCachesAfterFirstReadAndReflectsSetMaxBytesAndClear() {
        val root = Files.createTempDirectory("chat-cache-max-bytes").toFile()
        try {
            val store = ChatCacheStore(root)
            val customCap = 42L * 1024L * 1024L
            store.setMaxBytes(customCap)

            // Fresh store reads meta.json once and caches the value.
            val freshStore = ChatCacheStore(root)
            assertEquals(customCap, freshStore.getMaxBytes())

            // Delete meta.json on disk; subsequent getMaxBytes must be served from memory.
            val metaFile = File(root, "meta.json")
            assertTrue(metaFile.delete())
            assertEquals(customCap, freshStore.getMaxBytes())

            // setMaxBytes updates the cached value immediately.
            val updatedCap = 64L * 1024L * 1024L
            freshStore.setMaxBytes(updatedCap)
            assertEquals(updatedCap, freshStore.getMaxBytes())

            // clear() resets cachedMaxBytes so subsequent read returns default.
            freshStore.clear()
            assertEquals(ChatCacheLimits.DEFAULT_MAX_BYTES, freshStore.getMaxBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fallbackMediaResolverResolvePathAsyncRunsOffCallingThread() =
        runBlocking {
            val callingThread = Thread.currentThread().name
            val resolvedThread = AtomicReference<String?>()
            val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-resolver-io") }
            val dispatcher = executor.asCoroutineDispatcher()
            FallbackMediaResolver.ioDispatcher = dispatcher
            FallbackMediaResolver.onResolvePathInvoked = {
                resolvedThread.set(Thread.currentThread().name)
            }
            val tempFile = Files.createTempFile("resolver-async", ".jpg").toFile().apply { writeText("img") }
            try {
                assertNull(FallbackMediaResolver.resolvePathAsync(context, null))
                assertNull(FallbackMediaResolver.resolvePathAsync(context, "   "))

                val resolved = FallbackMediaResolver.resolvePathAsync(context, tempFile.absolutePath)
                assertEquals(tempFile.absolutePath, resolved)
                assertTrue(resolvedThread.get()?.startsWith("test-resolver-io") == true)
                assertNotEquals(callingThread, resolvedThread.get())
            } finally {
                dispatcher.close()
                executor.shutdownNow()
                tempFile.delete()
            }
        }

    @Test
    fun chatExportDialogResolvesSdAvailabilityOffMainThread() {
        val fakeSdDir = Files.createTempDirectory("export-dialog-sd").toFile()
        val originalDetector = StorageManager.sdCardDetector
        val detectorThread = AtomicReference<String?>()
        val detectorLatch = CountDownLatch(1)
        val mainThread = Thread.currentThread().name

        StorageManager.sdCardDetector = {
            detectorThread.set(Thread.currentThread().name)
            detectorLatch.countDown()
            fakeSdDir
        }
        // A background SD refresh from an earlier test can cache a
        // null result after setUp's invalidate but before the fake
        // detector above is installed; the dialog would then read
        // that stale cache and never invoke the fake. Invalidating
        // after installing it closes the race: refresh and
        // invalidate share StorageManager's monitor, so any refresh
        // already running finishes (and is cleared) first, and any
        // later refresh uses the fake detector.
        StorageManager.invalidateCache()

        try {
            val dialog = ChatExportDialog(context, chatId = 1L, chatTitle = "Async Export", onStartExport = {})
            dialog.show()

            val btnStorage = dialog.findViewById<Button>(R.id.btn_toggle_storage)
            assertNotNull(btnStorage)

            // Pump the paused main looper while waiting: the dialog
            // coroutine starts on Dispatchers.Main, so blocking here
            // without idling would starve it.
            val detectorDeadline = System.currentTimeMillis() + 10_000L
            while (!detectorLatch.await(10, TimeUnit.MILLISECONDS) && System.currentTimeMillis() < detectorDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertTrue("Expected SD detector to run", detectorLatch.count == 0L)

            val deadline = System.currentTimeMillis() + 10_000L
            while (!btnStorage.text.toString().contains("MicroSD Card") && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }

            assertTrue("Expected MicroSD Card destination after async check", btnStorage.text.toString().contains("MicroSD Card"))
            assertNotNull("Expected SD detector to have been invoked", detectorThread.get())
            assertNotEquals("SD detection must not run on the main thread", mainThread, detectorThread.get())
            dialog.dismiss()
        } finally {
            StorageManager.sdCardDetector = originalDetector
            StorageManager.invalidateCache()
            fakeSdDir.deleteRecursively()
        }
    }

    @Test
    fun mediaViewerDialogResolvesMediaPathOffMainThread() {
        val mainThread = Thread.currentThread().name
        val resolveThread = AtomicReference<String?>()
        val resolveLatch = CountDownLatch(1)
        FallbackMediaResolver.onResolvePathInvoked = {
            resolveThread.set(Thread.currentThread().name)
            resolveLatch.countDown()
        }
        val missingPath = File(context.cacheDir, "offload_missing_${System.nanoTime()}.jpg").absolutePath
        val msg =
            MessageModel(
                id = 99L,
                chatId = 100L,
                senderName = "Test",
                text = "Photo",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = missingPath,
                mediaFileId = 42,
            )

        val dialog = MediaViewerDialog(context, msg, {}, {})
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Expected FallbackMediaResolver.resolvePath to run", resolveLatch.await(5, TimeUnit.SECONDS))
        assertNotEquals("MediaViewerDialog must resolve media path off the main thread", mainThread, resolveThread.get())
        dialog.dismiss()
    }

    @Test
    fun voicePlayerPlayAsyncResolvesPathOffCallingThread() =
        runBlocking {
            val callingThread = Thread.currentThread().name
            val resolveThread = AtomicReference<String?>()
            val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-voice-resolver-io") }
            val dispatcher = executor.asCoroutineDispatcher()
            FallbackMediaResolver.ioDispatcher = dispatcher
            FallbackMediaResolver.onResolvePathInvoked = {
                resolveThread.set(Thread.currentThread().name)
            }

            val player = VoicePlayer(context)
            val mockMediaPlayer = mock(MediaPlayer::class.java)
            player.mediaPlayerFactory = { mockMediaPlayer }
            try {
                val started = player.playAsync(path = "/fake/async_voice.ogg", onCompletion = {})
                assertTrue(started)
                assertTrue(resolveThread.get()?.startsWith("test-voice-resolver-io") == true)
                assertNotEquals(callingThread, resolveThread.get())
                player.stop()
            } finally {
                dispatcher.close()
                executor.shutdownNow()
            }
        }

    @Test
    fun mcpMessageAssistDescribeImageResolvesPathOffMainThread() {
        val mainThread = Thread.currentThread().name
        val resolveThread = AtomicReference<String?>()
        val resolveLatch = CountDownLatch(1)
        FallbackMediaResolver.onResolvePathInvoked = {
            resolveThread.set(Thread.currentThread().name)
            resolveLatch.countDown()
        }

        val controller = Robolectric.buildActivity(TestLifecycleActivity::class.java).create().start().resume()
        val activity = controller.get()
        val notifications = mutableListOf<String>()
        val assist =
            McpMessageAssistDialogs(
                activity = activity,
                telegramManager = mock(TelegramManager::class.java),
                notify = { msg, _ -> notifications.add(msg) },
                readAloud = { mock(ReadAloudDialogs::class.java) },
            )
        val missingMsg =
            MessageModel(
                id = 7L,
                chatId = 10L,
                senderName = "Test",
                text = "",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = File(context.cacheDir, "mcp_missing_${System.nanoTime()}.jpg").absolutePath,
            )

        assist.describeMessageImage(missingMsg)
        assertTrue("Expected async path resolution in describeMessageImage", resolveLatch.await(5, TimeUnit.SECONDS))
        assertNotEquals("describeMessageImage must resolve path off the main thread", mainThread, resolveThread.get())

        val deadline = System.currentTimeMillis() + 3_000L
        while (notifications.isEmpty() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("Expected not-downloaded notification", notifications.isNotEmpty())
        controller.pause().stop().destroy()
    }

    @Test
    fun pickerResultHandlersCopiesAttachmentOffMainThread() {
        val mainThread = Thread.currentThread().name
        val copyThread = AtomicReference<String?>()
        val sendLatch = CountDownLatch(1)
        val sentPath = AtomicReference<String?>()

        val sourceFile = File(context.cacheDir, "picker_src_${System.nanoTime()}.txt").apply { writeText("hello") }
        val controller = Robolectric.buildActivity(TestLifecycleActivity::class.java).create().start().resume()
        val activity = controller.get()
        val host =
            object : PickerResultHost {
                override fun activeChat(): ChatModel =
                    ChatModel(
                        id = 123L,
                        title = "Test Chat",
                        lastMessage = "",
                        time = "12:00",
                        unreadCount = 0,
                        chatType = com.teleflip.app.model.ChatType.GROUP,
                        avatarLetters = "TC",
                    )

                override fun composeInput(): EditText? = null

                override fun activeReplyMessageId(): Long = 0L

                override fun commitInputEngines() = Unit

                override fun launchAlbumPicker() = Unit

                override fun takePickerUriPermission(uri: Uri): Boolean {
                    copyThread.set(Thread.currentThread().name)
                    return true
                }

                override fun clearReplyOrEditMode() = Unit
            }
        val handlers =
            PickerResultHandlers(
                activity = activity,
                telegramManager = mock(TelegramManager::class.java),
                notify = { _, _ -> },
                host = host,
            )

        try {
            val resultIntent = Intent().setData(Uri.fromFile(sourceFile))
            handlers.handlePickerResult(
                result = ActivityResult(Activity.RESULT_OK, resultIntent),
                ext = "txt",
                successToast = "Sent",
                sendAction = { _, path, _, _ ->
                    sentPath.set(path)
                    sendLatch.countDown()
                },
            )

            val deadline = System.currentTimeMillis() + 3_000L
            while (sendLatch.count > 0 && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertEquals("Expected sendAction callback after IO copy", 0L, sendLatch.count)
            assertNotNull(sentPath.get())
            assertNotNull(copyThread.get())
            assertNotEquals("Picker copy must run off the main thread", mainThread, copyThread.get())
            sentPath.get()?.let { File(it).delete() }
        } finally {
            sourceFile.delete()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun sendTextAsDocumentWritesCacheFileOffCallingThread() {
        val callingThread = Thread.currentThread().name
        val sendThread = AtomicReference<String?>()
        val sentFilePath = AtomicReference<String?>()
        val sendLatch = CountDownLatch(1)
        val mockClient = mock(org.drinkless.tdlib.Client::class.java)
        org.mockito.Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<org.drinkless.tdlib.TdApi.Function<*>>(0)
            if (fn is org.drinkless.tdlib.TdApi.SendMessage) {
                val doc = fn.inputMessageContent as? org.drinkless.tdlib.TdApi.InputMessageDocument
                val local = doc?.document?.document as? org.drinkless.tdlib.TdApi.InputFileLocal
                if (local != null) {
                    sendThread.set(Thread.currentThread().name)
                    sentFilePath.set(local.path)
                    sendLatch.countDown()
                }
            }
            Unit
        }.`when`(mockClient).send(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())

        val manager = TelegramManager(context)
        manager.setTdClientForTesting(mockClient)
        val payload = "A".repeat(4200)
        try {
            manager.sendTextAsDocument(chatId = 99L, text = payload)
            assertTrue("Expected sendTextAsDocument to dispatch off calling thread", sendLatch.await(5, TimeUnit.SECONDS))
            assertNotNull(sendThread.get())
            assertNotEquals("sendTextAsDocument must not write on calling thread", callingThread, sendThread.get())
            val writtenFile = File(sentFilePath.get()!!)
            assertTrue("Expected .txt cache file to exist", writtenFile.exists())
            assertEquals(payload, writtenFile.readText(Charsets.UTF_8))
            writtenFile.delete()
        } finally {
            TelegramManager.resetInstanceForTesting()
        }
    }

    class TestLifecycleActivity : AppCompatActivity()
}
