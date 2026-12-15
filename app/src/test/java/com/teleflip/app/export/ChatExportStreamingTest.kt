package com.teleflip.app.export

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.StringWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatExportStreamingTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ExportStagingConfig.availableSpaceProvider = { dir -> dir.usableSpace }
    }

    @After
    fun tearDown() {
        ExportStagingConfig.availableSpaceProvider = { dir -> dir.usableSpace }
    }

    @Test
    fun testWriteJsonAndWriteHtml_sequenceMatchesBufferedWrappersExactly() {
        val messages =
            listOf(
                ExportMessage(
                    messageId = 1L,
                    timestamp = 1700000000L,
                    dateFormatted = "2026-10-19 08:00:00",
                    senderId = 10L,
                    senderName = "Alice & <Bob>",
                    text = "Line 1\nLine 2 \"quoted\" \\ slash",
                    attachmentType = null,
                    attachmentDetails = null,
                    isOutbound = false,
                ),
                ExportMessage(
                    messageId = 2L,
                    timestamp = 1700000060L,
                    dateFormatted = "2026-10-19 08:01:00",
                    senderId = 20L,
                    senderName = "Me",
                    text = "Photo caption 'single'",
                    attachmentType = "Photo",
                    attachmentDetails = "1280x720",
                    isOutbound = true,
                ),
            )

        val jsonWriter = StringWriter()
        ChatExportFormatter.writeJson(
            writer = jsonWriter,
            chatId = 42L,
            chatTitle = "Chat <\"Title\">",
            totalCount = messages.size,
            messages = messages.asSequence(),
            exportedAt = "2026-10-19 09:00:00",
        )
        assertEquals(
            ChatExportFormatter.formatToJson(42L, "Chat <\"Title\">", messages, "2026-10-19 09:00:00"),
            jsonWriter.toString(),
        )

        val htmlWriter = StringWriter()
        ChatExportFormatter.writeHtml(
            writer = htmlWriter,
            chatId = 42L,
            chatTitle = "Chat <\"Title\">",
            totalCount = messages.size,
            messages = messages.asSequence(),
            exportedAt = "2026-10-19 09:00:00",
        )
        assertEquals(
            ChatExportFormatter.formatToHtml(42L, "Chat <\"Title\">", messages, "2026-10-19 09:00:00"),
            htmlWriter.toString(),
        )
    }

    @Test
    fun testExportChatHistory_reverseChunkAssemblyProducesOldestFirstOrderAndCleansStaging(): Unit =
        runBlocking {
            val mockManager = mock(TelegramManager::class.java)

            // Batch 0 (newest): ids 200..101, timestamps 1700000200..1700000101 (newest first)
            val batch0 =
                (0 until 100).map { i ->
                    val seq = 200 - i
                    buildTextMessage(
                        id = seq.toLong(),
                        date = 1700000000 + seq,
                        text = "Message #$seq\nWith <tag> & \"quotes\"",
                    )
                }
            // Batch 1 (oldest): ids 100..1, timestamps 1700000100..1700000001 (newest first)
            val batch1 =
                (0 until 100).map { i ->
                    val seq = 100 - i
                    buildTextMessage(
                        id = seq.toLong(),
                        date = 1700000000 + seq,
                        text = "Message #$seq\nWith <tag> & \"quotes\"",
                    )
                }

            `when`(mockManager.getChatHistoryBatch(101L, 0L, 100)).thenReturn(batch0)
            `when`(mockManager.getChatHistoryBatch(101L, 101L, 100)).thenReturn(batch1)
            `when`(mockManager.getChatHistoryBatch(101L, 1L, 100)).thenReturn(emptyList())
            `when`(mockManager.resolveSenderName(any())).thenReturn("Alice")

            val resultDeferred = CompletableDeferred<Result<List<ExportedFile>>>()
            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = CoroutineScope(Dispatchers.IO),
                    telegramManager = mockManager,
                    chatId = 101L,
                    chatTitle = "Reverse Order Chat",
                    format = ExportFormat.BOTH,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = {},
                    onComplete = { resultDeferred.complete(it) },
                )

            job.join()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val result = resultDeferred.await()
            assertTrue("Export failed: ${result.exceptionOrNull()}", result.isSuccess)

            val files = result.getOrNull()!!
            assertEquals(2, files.size)
            val jsonFile = files.first { it.name.endsWith(".json") }.file!!
            val htmlFile = files.first { it.name.endsWith(".html") }.file!!

            val jsonObj = JSONObject(jsonFile.readText())
            assertEquals(200, jsonObj.getInt("message_count"))
            val arr = jsonObj.getJSONArray("messages")
            assertEquals(200, arr.length())
            assertEquals(1L, arr.getJSONObject(0).getLong("id"))
            assertEquals(1700000001L, arr.getJSONObject(0).getLong("timestamp"))
            assertEquals(200L, arr.getJSONObject(199).getLong("id"))
            assertEquals(1700000200L, arr.getJSONObject(199).getLong("timestamp"))

            val htmlText = htmlFile.readText()
            assertTrue(htmlText.contains("Total Messages:</strong> 200"))
            val idxFirst = htmlText.indexOf("Message #1<br>")
            val idxLast = htmlText.indexOf("Message #200<br>")
            assertTrue("Oldest message should appear before newest in HTML", idxFirst in 0 until idxLast)

            assertStagingDirsDeleted("chat_export_engine_101_")
            jsonFile.delete()
            htmlFile.delete()
        }

    @Test
    @Suppress("ExplicitGarbageCollectionCall")
    fun testExportChatHistory_tenThousandMessagesBoundedHeapVsBaseline(): Unit =
        runBlocking {
            val totalMessages = 10_000
            val batchSize = 100
            val payloadSuffix = "x".repeat(1_536)
            val mockManager = mock(TelegramManager::class.java)

            // Generate each 100-message batch on demand so the test fixture itself does not hold all 10k messages.
            `when`(mockManager.getChatHistoryBatch(anyLongValue(9001L), org.mockito.ArgumentMatchers.anyLong(), anyIntValue(100)))
                .thenAnswer { invocation ->
                    val fromId = invocation.arguments[1] as Long
                    val startId = if (fromId == 0L) totalMessages.toLong() else fromId - 1L
                    if (startId <= 0L) {
                        emptyList<TdApi.Message>()
                    } else {
                        val count = minOf(batchSize.toLong(), startId).toInt()
                        (0 until count).map { offset ->
                            val id = startId - offset
                            buildTextMessage(
                                id = id,
                                date = 1700000000 + id.toInt(),
                                text = "Msg#$id:$payloadSuffix",
                            )
                        }
                    }
                }
            `when`(mockManager.resolveSenderName(any())).thenReturn("BenchmarkUser")

            val progressCalls = AtomicInteger(0)
            var peakStreamingDelta = 0L
            System.gc()
            val baselineHeap = usedHeapBytes()

            val resultDeferred = CompletableDeferred<Result<List<ExportedFile>>>()
            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = CoroutineScope(Dispatchers.IO),
                    telegramManager = mockManager,
                    chatId = 9001L,
                    chatTitle = "10k Benchmark",
                    format = ExportFormat.BOTH,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = {
                        progressCalls.incrementAndGet()
                        val delta = (usedHeapBytes() - baselineHeap).coerceAtLeast(0L)
                        if (delta > peakStreamingDelta) peakStreamingDelta = delta
                    },
                    onComplete = { resultDeferred.complete(it) },
                )

            job.join()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val result = resultDeferred.await()
            assertTrue("10k export failed: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals(100, progressCalls.get())

            val files = result.getOrNull()!!
            val jsonFile = files.first { it.name.endsWith(".json") }.file!!
            val htmlFile = files.first { it.name.endsWith(".html") }.file!!
            assertTrue(jsonFile.length() > 15_000_000L)
            assertTrue(htmlFile.length() > 15_000_000L)

            val jsonHeader = jsonFile.bufferedReader().use { r -> (1..6).mapNotNull { r.readLine() }.joinToString("\n") }
            assertTrue(jsonHeader.contains("\"message_count\": 10000"))
            val htmlHeader = htmlFile.bufferedReader().use { r -> (1..40).mapNotNull { r.readLine() }.joinToString("\n") }
            assertTrue(htmlHeader.contains("Total Messages:</strong> 10000"))

            // Measure retained heap of the old buffered path (all 10k ExportMessages + formatted JSON string)
            System.gc()
            val afterStreamingHeap = usedHeapBytes()
            val bufferedList =
                (1..totalMessages).map { i ->
                    ExportMessage(
                        messageId = i.toLong(),
                        timestamp = 1700000000L + i,
                        dateFormatted = "2026-10-19 08:00:00",
                        senderId = 1L,
                        senderName = "BenchmarkUser",
                        text = "Msg#$i:$payloadSuffix",
                    )
                }
            val bufferedJson = ChatExportFormatter.formatToJson(9001L, "10k Benchmark", bufferedList, "2026-10-19 08:00:00")
            System.gc()
            val bufferedRetained = (usedHeapBytes() - afterStreamingHeap).coerceAtLeast(1L)
            assertNotNull(bufferedJson)
            assertTrue(
                "Expected streaming retained heap (${afterStreamingHeap - baselineHeap}) to be lower than buffered ($bufferedRetained)",
                (afterStreamingHeap - baselineHeap) < bufferedRetained,
            )

            assertStagingDirsDeleted("chat_export_engine_9001_")
            jsonFile.delete()
            htmlFile.delete()
        }

    @Test
    fun testExportChatHistory_cancellationDuringMultiBatchRemovesStagingAndPartialFiles(): Unit =
        runBlocking {
            val mockManager = mock(TelegramManager::class.java)
            val batch0 = (0 until 100).map { i -> buildTextMessage(id = (200 - i).toLong(), date = 1700000200 - i, text = "B0-$i") }

            val exportDir = ChatExportEngine.getExportDirectory(context)
            val beforeFiles = exportDir.listFiles()?.map { it.name }?.toSet().orEmpty()

            val jobHolder = arrayOfNulls<kotlinx.coroutines.Job>(1)
            // The export runs on Dispatchers.IO and can reach the second
            // batch before the test thread stores the job below; cancelling
            // a still-null holder would no-op and the export would finish
            // successfully. Gate the second batch on the holder being set.
            val jobReady = CountDownLatch(1)
            `when`(mockManager.getChatHistoryBatch(303L, 0L, 100)).thenReturn(batch0)
            `when`(mockManager.getChatHistoryBatch(303L, 101L, 100)).thenAnswer {
                assertTrue(jobReady.await(10, TimeUnit.SECONDS))
                jobHolder[0]?.cancel()
                emptyList<TdApi.Message>()
            }
            `when`(mockManager.resolveSenderName(any())).thenReturn("Alice")

            val resultDeferred = CompletableDeferred<Result<List<ExportedFile>>>()
            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = CoroutineScope(Dispatchers.IO),
                    telegramManager = mockManager,
                    chatId = 303L,
                    chatTitle = "CancelMidStream",
                    format = ExportFormat.BOTH,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = {},
                    onComplete = { resultDeferred.complete(it) },
                )
            jobHolder[0] = job
            jobReady.countDown()

            job.join()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val result = resultDeferred.await()
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is CancellationException)

            assertStagingDirsDeleted("chat_export_engine_303_")
            val afterFiles = exportDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            val newlyCreated = (afterFiles - beforeFiles).filter { it.contains("CancelMidStream") }
            assertTrue("No partial export files should remain: $newlyCreated", newlyCreated.isEmpty())
        }

    @Test
    fun testExportChatHistory_insufficientCacheSpaceFailsCleanly(): Unit =
        runBlocking {
            ExportStagingConfig.availableSpaceProvider = { 128L * 1024L }
            val mockManager = mock(TelegramManager::class.java)
            val resultDeferred = CompletableDeferred<Result<List<ExportedFile>>>()

            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = CoroutineScope(Dispatchers.IO),
                    telegramManager = mockManager,
                    chatId = 404L,
                    chatTitle = "LowSpace",
                    format = ExportFormat.JSON,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = {},
                    onComplete = { resultDeferred.complete(it) },
                )

            job.join()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val result = resultDeferred.await()
            assertTrue(result.isFailure)
            val msg = result.exceptionOrNull()?.message.orEmpty()
            assertTrue("Expected clear storage space error, got: $msg", msg.contains("Insufficient cache storage space"))
            assertStagingDirsDeleted("chat_export_engine_404_")
        }

    private fun buildTextMessage(
        id: Long,
        date: Int,
        text: String,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.date = date
            this.senderId = TdApi.MessageSenderUser(1L)
            this.isOutgoing = id % 2L == 0L
            this.content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
        }

    private fun assertStagingDirsDeleted(prefix: String) {
        val cacheRoot = context.cacheDir ?: context.filesDir
        val leftover = cacheRoot.listFiles()?.filter { it.name.startsWith(prefix) }.orEmpty()
        assertFalse("Temporary staging dirs should be deleted: $leftover", leftover.isNotEmpty())
    }

    private fun usedHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun anyLongValue(value: Long): Long = org.mockito.ArgumentMatchers.eq(value)

    private fun anyIntValue(value: Int): Int = org.mockito.ArgumentMatchers.eq(value)
}
