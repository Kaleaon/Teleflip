package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.StickerItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`

class TelegramMediaDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var manager: TelegramManager
    private lateinit var client: Client
    private val pendingDownloadStore = mutableSetOf<String>()

    @Before
    fun setUp() {
        // runTest installs a test Main dispatcher that outlives the test and breaks
        // the next scope.launch(Dispatchers.Main) ("main looper is not available");
        // Unconfined keeps Main usable for every test in this file (speech-test fix).
        setTestMainDispatcher(UnconfinedTestDispatcher())
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        `when`(prefs.getString(anyString(), any())).thenReturn("NEVER")
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(prefs.getStringSet(anyString(), any())).thenAnswer { invocation ->
            val key = invocation.getArgument<String>(0)
            if (key == "pending_download_file_ids") pendingDownloadStore.toSet() else emptySet<String>()
        }
        `when`(editor.putStringSet(anyString(), any())).thenAnswer { invocation ->
            val key = invocation.getArgument<String>(0)
            if (key == "pending_download_file_ids") {
                @Suppress("UNCHECKED_CAST")
                val next = invocation.getArgument<Set<String>>(1)
                pendingDownloadStore.clear()
                pendingDownloadStore.addAll(next)
            }
            editor
        }
        manager = TelegramManager(context)
        client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun file(
        id: Int,
        path: String = "",
        complete: Boolean = false,
    ) = TdApi.File().apply {
        this.id = id
        local =
            TdApi.LocalFile().apply {
                this.path = path
                isDownloadingCompleted = complete
                canBeDownloaded = true
            }
    }

    private fun progressFile(
        id: Int,
        downloadedSize: Long,
        expectedSize: Long = 0L,
        size: Long = 0L,
    ) = TdApi.File().apply {
        this.id = id
        this.expectedSize = expectedSize
        this.size = size
        local =
            TdApi.LocalFile().apply {
                path = ""
                isDownloadingActive = true
                isDownloadingCompleted = false
                canBeDownloaded = true
                this.downloadedSize = downloadedSize
            }
    }

    private fun photo(
        file: TdApi.File,
        id: Long = 1L,
    ) = TdApi.Message().apply {
        this.id = id
        chatId = 10L
        isOutgoing = true
        content =
            TdApi.MessagePhoto().apply {
                this.photo = TdApi.Photo().apply { sizes = arrayOf(TdApi.PhotoSize("x", file, 800, 600, intArrayOf())) }
                caption = TdApi.FormattedText("Photo", emptyArray())
            }
    }

    @Test
    fun replacingAttachmentClearsPreviousDownloadedImage() {
        val oldFile = folder.newFile("old-photo.jpg")
        manager.onResult(TdApi.UpdateNewMessage(photo(file(7, oldFile.absolutePath, true))))
        manager.onResult(TdApi.UpdateMessageContent(10L, 1L, photo(file(8)).content))
        val updated = manager.messages.value[10L]!!.single()
        assertEquals(8, updated.mediaFileId)
        assertNull(updated.mediaFilePath)
    }

    @Test
    fun manualDownloadWorksWithAutomaticDownloadsDisabled() {
        manager.onResult(TdApi.UpdateNewMessage(photo(file(7))))
        verifyNoInteractions(client)
        manager.downloadFilePriority(7)
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(client).send(captor.capture(), any())
        assertEquals(7, (captor.value as TdApi.DownloadFile).fileId)
    }

    @Test
    fun completedUpdateRefreshesEveryMessageAndCustomEmojiUsingFile() {
        val actual = folder.newFile("sticker.webp")
        val first = MessageModel(1L, 10L, "You", "", "", true, mediaFileId = 7, mediaType = MediaType.STICKER)
        manager.setMessagesForTesting(mapOf(10L to listOf(first), 20L to listOf(first.copy(id = 2L, chatId = 20L))))
        TelegramManager.registerCustomEmojiSticker("custom_emoji_9", StickerItem(7))
        manager.onResult(TdApi.UpdateFile(file(7, actual.path, true)))
        assertTrue(manager.messages.value.values.flatten().all { it.mediaFilePath == actual.path })
        assertEquals(actual.path, TelegramManager.getCustomEmojiFilePath("custom_emoji_9"))
    }

    @Test
    fun completionBeforeMessageInsertionIsNotLost() {
        val actual = folder.newFile("photo.jpg")
        manager.onResult(TdApi.UpdateFile(file(7, actual.path, true)))
        manager.onResult(TdApi.UpdateNewMessage(photo(file(7))))
        assertEquals(actual.path, manager.messages.value[10L]?.single()?.mediaFilePath)
    }

    @Test
    fun downloadResponseUpdatesMessageWithoutRequiringAnotherUpdateFile() {
        val actual = folder.newFile("photo.jpg")
        manager.onResult(TdApi.UpdateNewMessage(photo(file(7))))
        doAnswer { invocation ->
            invocation.getArgument<Client.ResultHandler>(1).onResult(file(7, actual.path, true))
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
        manager.downloadFilePriority(7)
        assertEquals(actual.path, manager.messages.value[10L]?.single()?.mediaFilePath)
    }

    @Test
    fun downloadFailureReleasesWaiterImmediately() =
        runTest {
            doAnswer { invocation ->
                val result = if (invocation.getArgument<TdApi.Function<*>>(0) is TdApi.GetFile) file(7) else TdApi.Error(400, "FILE_REFERENCE_EXPIRED")
                invocation.getArgument<Client.ResultHandler>(1).onResult(result)
                null
            }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
            assertNull(manager.downloadFileSuspending(7))
            assertTrue(manager.fileDownloadWaiters.isEmpty())
            // operationError is user-facing: TdlibErrorPolicy maps the raw
            // code to plain language (the raw code stays in the failed-
            // download record, asserted in downloadErrorClearsPendingId's
            // sibling test).
            assertEquals(
                "This media is no longer available. Reopen the chat and try again.",
                manager.operationError.value,
            )
        }

    @Test
    fun evictedOrMissingFilesDoNotKeepStalePaths() {
        val missing = folder.root.resolve("deleted.jpg")
        manager.onResult(TdApi.UpdateNewMessage(photo(file(7, missing.path, true))))
        assertNull(manager.messages.value[10L]?.single()?.mediaFilePath)
        val actual = folder.newFile("existing.jpg")
        manager.onResult(TdApi.UpdateFile(file(7, actual.path, true)))
        actual.delete()
        manager.onResult(TdApi.UpdateFile(file(7, actual.path, true)))
        assertNull(manager.messages.value[10L]?.single()?.mediaFilePath)
    }

    @Test
    fun largestPhotoSizeIsSelectedEvenWhenSizesAreNotSorted() {
        val message = photo(file(7))
        (message.content as TdApi.MessagePhoto).photo.sizes =
            arrayOf(
                TdApi.PhotoSize("x", file(7), 800, 600, intArrayOf()),
                TdApi.PhotoSize("s", file(8), 90, 90, intArrayOf()),
            )
        manager.onResult(TdApi.UpdateNewMessage(message))
        assertEquals(7, manager.messages.value[10L]?.single()?.mediaFileId)
    }

    @Test
    fun downloadRequestRecordsPendingId() {
        manager.downloadFilePriority(7)
        assertTrue(pendingDownloadStore.contains("7"))
    }

    @Test
    fun downloadFilePriorityUsesHighPriority() {
        manager.downloadFilePriority(7)
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(client).send(captor.capture(), any())
        val download = captor.value as TdApi.DownloadFile
        assertEquals(7, download.fileId)
        assertEquals(32, download.priority)
    }

    @Test
    fun completedUpdateClearsPendingId() {
        val actual = folder.newFile("photo.jpg")
        manager.downloadFilePriority(7)
        assertTrue(pendingDownloadStore.contains("7"))
        manager.onResult(TdApi.UpdateFile(file(7, actual.path, true)))
        assertTrue(pendingDownloadStore.isEmpty())
    }

    @Test
    fun downloadErrorClearsPendingId() {
        doAnswer { invocation ->
            invocation.getArgument<Client.ResultHandler>(1).onResult(TdApi.Error(400, "FILE_REFERENCE_EXPIRED"))
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
        manager.downloadFilePriority(7)
        assertTrue(pendingDownloadStore.isEmpty())
    }

    @Test
    fun resumePendingDownloadsReissuesIncompleteAndSkipsComplete() =
        runTest {
            val complete = folder.newFile("done.jpg")
            pendingDownloadStore.addAll(listOf("7", "8"))
            doAnswer { invocation ->
                val fn = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                when (fn) {
                    is TdApi.GetFile -> handler.onResult(if (fn.fileId == 8) file(8, complete.path, true) else file(fn.fileId))
                    is TdApi.DownloadFile -> handler.onResult(file(fn.fileId))
                    else -> handler.onResult(TdApi.Error(400, "unexpected"))
                }
                null
            }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
            manager.resumePendingDownloads()
            val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            verify(client, atLeastOnce()).send(captor.capture(), any())
            val downloads = captor.allValues.filterIsInstance<TdApi.DownloadFile>()
            assertEquals(listOf(7), downloads.map { it.fileId })
            assertEquals(listOf(1), downloads.map { it.priority })
            assertEquals(setOf("7"), pendingDownloadStore)
        }

    @Test
    fun downloadSurvivesStallFreeProgressButTimesOutOnStall() =
        runTest {
            doAnswer { invocation ->
                val fn = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                if (fn is TdApi.GetFile) handler.onResult(file(7))
                null
            }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
            val result = async { manager.downloadFileSuspending(7) }
            advanceTimeBy(10_000)
            manager.onResult(TdApi.UpdateFile(progressFile(7, 5_000)))
            advanceTimeBy(15_000)
            manager.onResult(TdApi.UpdateFile(progressFile(7, 12_000)))
            advanceTimeBy(15_000)
            assertFalse(result.isCompleted)
            advanceTimeBy(30_000)
            assertNull(result.await())
        }

    @Test
    fun savedGifsDoNotEagerlyDownloadAndEphemeralThumbnailUsesLowPriorityWithoutPendingPrefs() {
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.GetSavedAnimations) {
                val anim =
                    TdApi.Animation().apply {
                        animation = file(9)
                        duration = 3
                        fileName = "gif"
                    }
                handler.onResult(TdApi.Animations(arrayOf(anim)))
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
        manager.loadSavedGifs { }
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(client, atLeastOnce()).send(captor.capture(), any())
        val eagerDownloads = captor.allValues.filterIsInstance<TdApi.DownloadFile>()
        assertTrue("loadSavedGifs must not eagerly download uncached animations", eagerDownloads.isEmpty())
        assertFalse(pendingDownloadStore.contains("9"))

        assertTrue(manager.requestEphemeralFileDownload(9))
        val afterCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(client, atLeastOnce()).send(afterCaptor.capture(), any())
        val downloads = afterCaptor.allValues.filterIsInstance<TdApi.DownloadFile>()
        assertEquals(listOf(9), downloads.map { it.fileId })
        assertEquals(listOf(1), downloads.map { it.priority })
        assertFalse(pendingDownloadStore.contains("9"))
    }

    @Test
    fun chatAvatarFunnelUsesLowPriorityWithoutPendingPrefsWrite() {
        val chat =
            TdApi.Chat().apply {
                id = 10L
                title = "Avatar Chat"
                type = TdApi.ChatTypePrivate()
                photo =
                    TdApi.ChatPhotoInfo().apply {
                        small = file(11)
                        big = file(12)
                    }
            }
        manager.onResult(chat)
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(client, atLeastOnce()).send(captor.capture(), any())
        val downloads = captor.allValues.filterIsInstance<TdApi.DownloadFile>()
        assertEquals(listOf(11), downloads.map { it.fileId })
        // Startup/heap bundle (Dec 12): avatar downloads are
        // background fill-in — lowest priority, deduped in memory,
        // no pending-download prefs write per avatar.
        assertEquals(listOf(1), downloads.map { it.priority })
        assertFalse(pendingDownloadStore.contains("11"))
    }

    @Test
    fun downloadProgressFlowEmitsThrottledProgress() {
        manager.onResult(TdApi.UpdateFile(progressFile(7, 1_258_291, expectedSize = 5_033_164)))
        assertEquals(DownloadProgress(7, 1_258_291, 5_033_164, true), manager.downloadProgress.value[7])
        // Same integer percent inside the throttle window: suppressed.
        manager.onResult(TdApi.UpdateFile(progressFile(7, 1_300_000, expectedSize = 5_033_164)))
        assertEquals(1_258_291L, manager.downloadProgress.value[7]?.downloadedBytes)
        // Percent changed: emitted even inside the window.
        manager.onResult(TdApi.UpdateFile(progressFile(7, 1_510_000, expectedSize = 5_033_164)))
        assertEquals(1_510_000L, manager.downloadProgress.value[7]?.downloadedBytes)
    }

    @Test
    fun downloadProgressFlowRemovesEntryOnCompletion() {
        val actual = folder.newFile("done.jpg")
        manager.onResult(TdApi.UpdateFile(progressFile(7, 1_258_291, expectedSize = 5_033_164)))
        assertTrue(manager.downloadProgress.value.containsKey(7))
        manager.onResult(TdApi.UpdateFile(file(7, actual.path, true)))
        assertFalse(manager.downloadProgress.value.containsKey(7))
    }

    @Test
    fun downloadProgressFlowRetainsFailedEntryOnError() {
        doAnswer { invocation ->
            invocation.getArgument<Client.ResultHandler>(1).onResult(TdApi.Error(400, "FILE_REFERENCE_EXPIRED"))
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
        manager.onResult(TdApi.UpdateFile(progressFile(7, 1_258_291, expectedSize = 5_033_164)))
        assertTrue(manager.downloadProgress.value.containsKey(7))
        manager.downloadFilePriority(7)
        val failed = manager.downloadProgress.value[7]
        assertEquals(false, failed?.isActive)
        assertEquals(true, failed?.isFailed)
        assertEquals("FILE_REFERENCE_EXPIRED", failed?.errorMessage)
        assertEquals(1_258_291L, failed?.downloadedBytes)
        assertEquals(5_033_164L, failed?.totalBytes)
    }

    @Test
    fun downloadFileSuspendingMarksEntryFailedOnStallTimeout() =
        runTest {
            doAnswer { invocation ->
                val fn = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                if (fn is TdApi.GetFile) handler.onResult(file(7))
                null
            }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())
            val result = async { manager.downloadFileSuspending(7, noProgressTimeoutMs = 1_000L) }
            advanceTimeBy(1_500L)
            assertNull(result.await())
            val failed = manager.downloadProgress.value[7]
            assertEquals(true, failed?.isFailed)
            assertEquals(false, failed?.isActive)
            assertEquals("Download timed out", failed?.errorMessage)
            val rows = DownloadManagerPolicy.rows(manager.downloadProgress.value.values, emptyMap())
            assertEquals(listOf(7), rows.map { it.fileId })
            assertTrue(rows.single().isFailed)
        }

    @Test
    fun retryAndDismissFailedDownloadUpdateStateAndReissueRequest() {
        var shouldFail = true
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.DownloadFile && shouldFail) {
                handler.onResult(TdApi.Error(500, "NETWORK_UNREACHABLE"))
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

        manager.downloadFilePriority(7)
        assertTrue(manager.downloadProgress.value[7]?.isFailed == true)

        shouldFail = false
        manager.retryDownload(7)
        val retried = manager.downloadProgress.value[7]
        assertEquals(true, retried?.isActive)
        assertEquals(false, retried?.isFailed)
        assertEquals(null, retried?.errorMessage)

        // Fail again and dismiss
        shouldFail = true
        manager.downloadFilePriority(7)
        assertTrue(manager.downloadProgress.value[7]?.isFailed == true)
        manager.dismissFailedDownload(7)
        assertFalse(manager.downloadProgress.value.containsKey(7))
        assertTrue(DownloadManagerPolicy.rows(manager.downloadProgress.value.values, emptyMap()).isEmpty())
    }

    @Test
    fun retryAllAndClearFailedDownloadsOperateOnFailedEntries() {
        var shouldFail = true
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.DownloadFile && shouldFail) {
                handler.onResult(TdApi.Error(500, "TIMEOUT"))
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

        manager.onResult(TdApi.UpdateFile(progressFile(1, 100, expectedSize = 1000)))
        manager.downloadFilePriority(2)
        manager.downloadFilePriority(3)
        assertEquals(setOf(2, 3), manager.downloadProgress.value.values.filter { it.isFailed }.map { it.fileId }.toSet())

        shouldFail = false
        manager.retryAllFailedDownloads()
        assertTrue(manager.downloadProgress.value[2]?.isActive == true)
        assertTrue(manager.downloadProgress.value[2]?.isFailed == false)
        assertTrue(manager.downloadProgress.value[3]?.isActive == true)
        assertTrue(manager.downloadProgress.value[3]?.isFailed == false)

        shouldFail = true
        manager.downloadFilePriority(2)
        manager.downloadFilePriority(3)
        manager.clearFailedDownloads()
        assertTrue(manager.downloadProgress.value.containsKey(1))
        assertFalse(manager.downloadProgress.value.containsKey(2))
        assertFalse(manager.downloadProgress.value.containsKey(3))
    }

    @Test
    fun retainedFailedDownloadsAreCappedAtFiftyEvictingOldestFirst() {
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.DownloadFile) {
                handler.onResult(TdApi.Error(500, "ERR_${fn.fileId}"))
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

        // Keep one active download to verify it is never evicted by the failed cap.
        manager.onResult(TdApi.UpdateFile(progressFile(999, 50, expectedSize = 100)))

        for (id in 1..55) {
            manager.downloadFilePriority(id)
        }

        val failedEntries = manager.downloadProgress.value.values.filter { it.isFailed }
        assertEquals(DownloadFlow.MAX_FAILED_DOWNLOADS, failedEntries.size)
        assertFalse(manager.downloadProgress.value.containsKey(1))
        assertFalse(manager.downloadProgress.value.containsKey(5))
        assertTrue(manager.downloadProgress.value.containsKey(6))
        assertTrue(manager.downloadProgress.value.containsKey(55))
        assertTrue(manager.downloadProgress.value.containsKey(999))
    }

    @Test
    fun downloadProgressFallsBackToFileSizeWhenExpectedSizeIsZero() {
        manager.onResult(TdApi.UpdateFile(progressFile(7, 500, size = 2_000)))
        assertEquals(2_000L, manager.downloadProgress.value[7]?.totalBytes)
        manager.onResult(TdApi.UpdateFile(progressFile(8, 500)))
        assertEquals(0L, manager.downloadProgress.value[8]?.totalBytes)
    }

    @Test
    fun audioAttachmentsKeepPlaybackMetadataAndDownloadIdentity() {
        val message =
            TdApi.Message().apply {
                id = 9L
                chatId = 10L
                isOutgoing = true
                content =
                    TdApi.MessageAudio().apply {
                        audio =
                            TdApi.Audio().apply {
                                audio = file(17)
                                duration = 45
                                mimeType = "audio/mpeg"
                            }
                        caption = TdApi.FormattedText("Music", emptyArray())
                    }
            }
        manager.onResult(TdApi.UpdateNewMessage(message))
        val model = manager.messages.value[10L]!!.single()
        assertEquals(MediaType.AUDIO, model.mediaType)
        assertEquals(45, model.durationSeconds)
        assertEquals(17, model.mediaFileId)
        assertEquals("audio/mpeg", model.mediaMimeType)
    }
}
