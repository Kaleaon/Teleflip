package com.teleflip.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.export.ExportStagingConfig
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class ChatExportConcurrentMediaTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var internalStorageDir: File
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        internalStorageDir = tempFolder.newFolder("InternalTeleFlip")
        cacheDir = tempFolder.newFolder("CacheDir")

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockContext.getExternalFilesDir(null)).thenReturn(internalStorageDir)
        `when`(mockContext.filesDir).thenReturn(internalStorageDir)
        `when`(mockContext.cacheDir).thenReturn(cacheDir)
        `when`(mockPrefs.getString(anyString(), anyString())).thenReturn("internal")

        ExportStagingConfig.availableSpaceProvider = { dir -> dir.usableSpace }
        mediaDownloadConcurrency = DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY
    }

    @After
    fun tearDown() {
        ExportStagingConfig.availableSpaceProvider = { dir -> dir.usableSpace }
        mediaDownloadConcurrency = DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY
    }

    @Test
    fun testExportChatStreaming_peakConcurrencyBoundedBetweenTwoAndFour(): Unit =
        runBlocking {
            val sourceFiles = createSourceFiles(count = 12, prefix = "stream_peak")
            val messages = buildUncachedPhotoMessages(count = 12, chatId = 101L)
            val tracker = ConcurrencyTracker()

            val result =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 101L,
                    chatTitle = "PeakStream",
                    options = photoOnlyOptions(),
                    batchProducer = { onBatch -> onBatch(messages.asReversed()) },
                    fileDownloader = { fileId ->
                        tracker.track {
                            delay(60L)
                            sourceFiles[fileId]?.absolutePath
                        }
                    },
                )

            assertTrue("Streaming export failed: ${result.exceptionOrNull()}", result.isSuccess)
            val peak = tracker.peakInFlight.get()
            assertTrue(
                "Expected peak concurrency in 2..$DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY, got $peak",
                peak in 2..DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY,
            )
            assertEquals(12, File(result.getOrNull()!!, "images").listFiles()?.size ?: 0)
            assertNoStagingLeftovers()
        }

    @Test
    fun testExportChat_peakConcurrencyBoundedBetweenTwoAndFour(): Unit =
        runBlocking {
            val sourceFiles = createSourceFiles(count = 12, prefix = "buffered_peak")
            val messages = buildUncachedPhotoMessages(count = 12, chatId = 102L)
            val tracker = ConcurrencyTracker()

            val result =
                ChatExportManager.exportChat(
                    context = mockContext,
                    chatId = 102L,
                    chatTitle = "PeakBuffered",
                    messages = messages,
                    options = photoOnlyOptions(),
                    fileDownloader = { fileId ->
                        tracker.track {
                            delay(60L)
                            sourceFiles[fileId]?.absolutePath
                        }
                    },
                )

            assertTrue("Buffered export failed: ${result.exceptionOrNull()}", result.isSuccess)
            val peak = tracker.peakInFlight.get()
            assertTrue(
                "Expected peak concurrency in 2..$DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY, got $peak",
                peak in 2..DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY,
            )
            assertEquals(12, File(result.getOrNull()!!, "images").listFiles()?.size ?: 0)
        }

    @Test
    fun testOutOfOrderCompletions_preserveDeterministicMessageOrderAndParity(): Unit =
        runBlocking {
            val sourceFiles = createSourceFiles(count = 8, prefix = "ooo")
            val chronologicalMessages =
                (1..8).map { i ->
                    MessageModel(
                        id = i.toLong(),
                        chatId = 202L,
                        senderName = if (i % 2 == 0) "You" else "Alice",
                        text = "Ordered message #$i",
                        time = "10:0$i",
                        isOutbound = i % 2 == 0,
                        status = MessageStatus.READ,
                        mediaType = if (i == 3) MediaType.NONE else MediaType.PHOTO,
                        mediaFileId = if (i == 3) 0 else i,
                    )
                }

            // Simulate out-of-order completion (lower IDs take longer) and one partial failure (fileId 5 -> null).
            val downloader: suspend (Int) -> String? = { fileId ->
                delay(((9 - fileId) * 15L).coerceAtLeast(10L))
                if (fileId == 5) null else sourceFiles[fileId]?.absolutePath
            }

            val bufferedRoot = tempFolder.newFolder("OrderedBuffered")
            `when`(mockContext.getExternalFilesDir(null)).thenReturn(bufferedRoot)
            `when`(mockContext.filesDir).thenReturn(bufferedRoot)
            val bufferedResult =
                ChatExportManager.exportChat(
                    context = mockContext,
                    chatId = 202L,
                    chatTitle = "OrderedChat",
                    messages = chronologicalMessages,
                    options = photoOnlyOptions(),
                    fileDownloader = downloader,
                )

            val streamingRoot = tempFolder.newFolder("OrderedStreaming")
            `when`(mockContext.getExternalFilesDir(null)).thenReturn(streamingRoot)
            `when`(mockContext.filesDir).thenReturn(streamingRoot)
            val newestFirst = chronologicalMessages.asReversed()
            val streamingResult =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 202L,
                    chatTitle = "OrderedChat",
                    options = photoOnlyOptions(),
                    batchProducer = { onBatch ->
                        onBatch(newestFirst.subList(0, 4))
                        onBatch(newestFirst.subList(4, newestFirst.size))
                    },
                    fileDownloader = downloader,
                )

            assertTrue(bufferedResult.isSuccess)
            assertTrue(streamingResult.isSuccess)
            val bufferedDir = bufferedResult.getOrNull()!!
            val streamingDir = streamingResult.getOrNull()!!

            val jsonText = File(streamingDir, "messages.json").readText()
            var previousIndex = -1
            for (i in 1..8) {
                val idx = jsonText.indexOf("Ordered message #$i")
                assertTrue("Message #$i should appear in oldest-first order", idx > previousIndex)
                previousIndex = idx
            }
            assertFalse("Failed media download should not emit a localRelativePath for msg 5", jsonText.contains("msg_5_"))
            assertTrue(jsonText.contains("images/msg_1_"))
            assertTrue(jsonText.contains("images/msg_8_"))

            val humanDateRegex = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""")
            val isoDateRegex = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z""")
            assertEquals(
                File(bufferedDir, "messages.html").readText().replace(humanDateRegex, "<DATE>"),
                File(streamingDir, "messages.html").readText().replace(humanDateRegex, "<DATE>"),
            )
            assertEquals(
                File(bufferedDir, "messages.txt").readText().replace(humanDateRegex, "<DATE>"),
                File(streamingDir, "messages.txt").readText().replace(humanDateRegex, "<DATE>"),
            )
            assertEquals(
                File(bufferedDir, "messages.json").readText().replace(isoDateRegex, "<DATE>"),
                File(streamingDir, "messages.json").readText().replace(isoDateRegex, "<DATE>"),
            )
            assertNoStagingLeftovers()
        }

    @Test
    fun testConcurrentDownloads_emitMonotonicMediaProgress(): Unit =
        runBlocking {
            val sourceFiles = createSourceFiles(count = 16, prefix = "mono")
            val messages = buildUncachedPhotoMessages(count = 16, chatId = 303L)
            val recordedCounts = Collections.synchronizedList(mutableListOf<Int>())

            val result =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 303L,
                    chatTitle = "MonotonicProgress",
                    options = photoOnlyOptions(),
                    batchProducer = { onBatch ->
                        val reversed = messages.asReversed()
                        onBatch(reversed.subList(0, 8))
                        onBatch(reversed.subList(8, 16))
                    },
                    fileDownloader = { fileId ->
                        delay(((fileId % 5) + 1) * 12L)
                        sourceFiles[fileId]?.absolutePath
                    },
                    onProgress = { progress ->
                        if (progress.stage == ExportStage.DOWNLOADING_MEDIA) {
                            assertTrue(
                                "mediaDownloaded (${progress.mediaDownloaded}) must not exceed totalMedia (${progress.totalMedia})",
                                progress.mediaDownloaded <= progress.totalMedia,
                            )
                            recordedCounts.add(progress.mediaDownloaded)
                        }
                    },
                )

            assertTrue(result.isSuccess)
            assertEquals((1..16).toList(), recordedCounts)
            assertNoStagingLeftovers()
        }

    @Test
    fun testCancellationWhileMultipleDownloadsSuspended_cleansUpStreamingExport(): Unit =
        runBlocking {
            val messages = buildUncachedPhotoMessages(count = 8, chatId = 404L)
            val allPermitsOccupied = CompletableDeferred<Unit>()
            val activeCount = AtomicInteger(0)
            val cancelledCount = AtomicInteger(0)
            val stages = Collections.synchronizedList(mutableListOf<ExportStage>())

            val job =
                launch {
                    ChatExportManager.exportChatStreaming(
                        context = mockContext,
                        chatId = 404L,
                        chatTitle = "CancelConcurrentStream",
                        options = photoOnlyOptions(),
                        batchProducer = { onBatch -> onBatch(messages.asReversed()) },
                        fileDownloader = {
                            if (activeCount.incrementAndGet() >= DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY) {
                                allPermitsOccupied.complete(Unit)
                            }
                            try {
                                CompletableDeferred<String?>().await()
                            } catch (e: CancellationException) {
                                cancelledCount.incrementAndGet()
                                throw e
                            }
                        },
                        onProgress = { stages.add(it.stage) },
                    )
                }

            allPermitsOccupied.await()
            job.cancel(CancellationException("User cancelled during concurrent media downloads"))
            job.join()

            assertTrue(
                "Expected at least $DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY cancelled downloads, got ${cancelledCount.get()}",
                cancelledCount.get() >= DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY,
            )
            assertEquals("Every started download must be cancelled", activeCount.get(), cancelledCount.get())
            assertTrue("Expected CANCELLED stage, got $stages", stages.contains(ExportStage.CANCELLED))
            assertNoStagingLeftovers()
            val exportsRoot = StorageManager.getExportDirectory(mockContext, StorageLocationType.INTERNAL)
            val leftovers = exportsRoot.listFiles()?.filter { it.name.startsWith("CancelConcurrentStream_") }.orEmpty()
            assertTrue("Partial export directory must be removed on cancel: $leftovers", leftovers.isEmpty())
        }

    @Test
    fun testCancellationWhileMultipleDownloadsSuspended_cleansUpBufferedExport(): Unit =
        runBlocking {
            val messages = buildUncachedPhotoMessages(count = 8, chatId = 405L)
            val allPermitsOccupied = CompletableDeferred<Unit>()
            val activeCount = AtomicInteger(0)
            val cancelledCount = AtomicInteger(0)
            val stages = Collections.synchronizedList(mutableListOf<ExportStage>())

            val job =
                launch {
                    ChatExportManager.exportChat(
                        context = mockContext,
                        chatId = 405L,
                        chatTitle = "CancelConcurrentBuffered",
                        messages = messages,
                        options = photoOnlyOptions(),
                        fileDownloader = {
                            if (activeCount.incrementAndGet() >= DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY) {
                                allPermitsOccupied.complete(Unit)
                            }
                            try {
                                CompletableDeferred<String?>().await()
                            } catch (e: CancellationException) {
                                cancelledCount.incrementAndGet()
                                throw e
                            }
                        },
                        onProgress = { stages.add(it.stage) },
                    )
                }

            allPermitsOccupied.await()
            job.cancel(CancellationException("User cancelled buffered export"))
            job.join()

            assertTrue(
                "Expected at least $DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY cancelled downloads, got ${cancelledCount.get()}",
                cancelledCount.get() >= DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY,
            )
            assertEquals("Every started download must be cancelled", activeCount.get(), cancelledCount.get())
            assertTrue("Expected CANCELLED stage, got $stages", stages.contains(ExportStage.CANCELLED))
            val exportsRoot = StorageManager.getExportDirectory(mockContext, StorageLocationType.INTERNAL)
            val leftovers = exportsRoot.listFiles()?.filter { it.name.startsWith("CancelConcurrentBuffered_") }.orEmpty()
            assertTrue("Partial buffered export directory must be removed on cancel: $leftovers", leftovers.isEmpty())
        }

    @Test
    fun testConcurrentMediaExportBenchmark_achievesAtLeastTwoPointFiveXSpeedup(): Unit =
        runBlocking {
            val mediaCount = 20
            val simulatedDelayMs = 100L
            val sourceFiles = createSourceFiles(count = mediaCount, prefix = "bench")
            val messages = buildUncachedPhotoMessages(count = mediaCount, chatId = 505L)

            val serialRoot = tempFolder.newFolder("BenchSerial")
            `when`(mockContext.getExternalFilesDir(null)).thenReturn(serialRoot)
            `when`(mockContext.filesDir).thenReturn(serialRoot)
            mediaDownloadConcurrency = 1
            val serialStartNs = System.nanoTime()
            val serialResult =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 505L,
                    chatTitle = "BenchmarkSerial",
                    options = photoOnlyOptions(),
                    batchProducer = { onBatch -> onBatch(messages.asReversed()) },
                    fileDownloader = { fileId ->
                        delay(simulatedDelayMs)
                        sourceFiles[fileId]?.absolutePath
                    },
                )
            val serialElapsedMs = (System.nanoTime() - serialStartNs) / 1_000_000.0
            assertTrue(serialResult.isSuccess)
            assertEquals(mediaCount, File(serialResult.getOrNull()!!, "images").listFiles()?.size ?: 0)

            val concurrentRoot = tempFolder.newFolder("BenchConcurrent")
            `when`(mockContext.getExternalFilesDir(null)).thenReturn(concurrentRoot)
            `when`(mockContext.filesDir).thenReturn(concurrentRoot)
            mediaDownloadConcurrency = DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY
            val concurrentStartNs = System.nanoTime()
            val concurrentResult =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 505L,
                    chatTitle = "BenchmarkConcurrent",
                    options = photoOnlyOptions(),
                    batchProducer = { onBatch -> onBatch(messages.asReversed()) },
                    fileDownloader = { fileId ->
                        delay(simulatedDelayMs)
                        sourceFiles[fileId]?.absolutePath
                    },
                )
            val concurrentElapsedMs = (System.nanoTime() - concurrentStartNs) / 1_000_000.0
            assertTrue(concurrentResult.isSuccess)
            assertEquals(mediaCount, File(concurrentResult.getOrNull()!!, "images").listFiles()?.size ?: 0)

            val speedup = serialElapsedMs / concurrentElapsedMs
            println(
                "ChatExport concurrent media benchmark: serial=${"%.1f".format(serialElapsedMs)}ms, " +
                    "concurrent(4)=${"%.1f".format(concurrentElapsedMs)}ms, speedup=${"%.2f".format(speedup)}x",
            )
            assertTrue(
                "Expected at least 2.5x speedup (serial=${"%.1f".format(serialElapsedMs)}ms, " +
                    "concurrent=${"%.1f".format(concurrentElapsedMs)}ms, speedup=${"%.2f".format(speedup)}x)",
                speedup >= 2.5,
            )
            assertNoStagingLeftovers()
        }

    private fun createSourceFiles(
        count: Int,
        prefix: String,
    ): Map<Int, File> =
        (1..count).associateWith { i ->
            tempFolder.newFile("${prefix}_$i.jpg").apply { writeText("media-bytes-$i") }
        }

    private fun buildUncachedPhotoMessages(
        count: Int,
        chatId: Long,
    ): List<MessageModel> =
        (1..count).map { i ->
            MessageModel(
                id = i.toLong(),
                chatId = chatId,
                senderName = "User$i",
                text = "Photo #$i",
                time = "12:${"%02d".format(i % 60)}",
                isOutbound = i % 2 == 0,
                status = MessageStatus.READ,
                mediaType = MediaType.PHOTO,
                mediaFilePath = null,
                mediaFileId = i,
            )
        }

    private fun photoOnlyOptions(): ChatExportOptions =
        ChatExportOptions(
            includeText = true,
            includePhotos = true,
            includeGifs = false,
            includeVideos = false,
            includeVoice = false,
            includeDocuments = false,
            targetStorageType = StorageLocationType.INTERNAL,
        )

    private fun assertNoStagingLeftovers() {
        val leftovers = cacheDir.listFiles()?.filter { it.name.startsWith("chat_export_mgr_") }.orEmpty()
        assertFalse("Staging folders must be cleaned up: $leftovers", leftovers.isNotEmpty())
    }

    private class ConcurrencyTracker {
        private val inFlight = AtomicInteger(0)
        val peakInFlight = AtomicInteger(0)

        suspend fun <T> track(block: suspend () -> T): T {
            val current = inFlight.incrementAndGet()
            peakInFlight.accumulateAndGet(current, Math::max)
            return try {
                block()
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }
}
