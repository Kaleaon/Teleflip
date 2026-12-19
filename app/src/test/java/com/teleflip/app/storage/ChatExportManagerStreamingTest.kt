package com.teleflip.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.export.ExportStagingConfig
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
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

class ChatExportManagerStreamingTest {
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
    }

    @After
    fun tearDown() {
        ExportStagingConfig.availableSpaceProvider = { dir -> dir.usableSpace }
    }

    @Test
    fun testExportChatStreaming_reverseChunkOrderAndPerBatchMediaCopy() =
        runBlocking {
            val photoFile = tempFolder.newFile("batch_photo.jpg").apply { writeText("jpg-data") }
            val docFile = tempFolder.newFile("report.pdf").apply { writeText("pdf-data") }

            // Batch 0 (newest): msg 4, msg 3 (photo)
            val batch0 =
                listOf(
                    MessageModel(
                        id = 4L,
                        chatId = 10L,
                        senderName = "Bob",
                        text = "Newest message \"4\"",
                        time = "10:04",
                        isOutbound = false,
                        status = MessageStatus.READ,
                    ),
                    MessageModel(
                        id = 3L,
                        chatId = 10L,
                        senderName = "You",
                        text = "Photo caption & <tag>",
                        time = "10:03",
                        isOutbound = true,
                        status = MessageStatus.READ,
                        mediaType = MediaType.PHOTO,
                        mediaFilePath = photoFile.absolutePath,
                    ),
                )
            // Batch 1 (oldest): msg 2 (cloud doc), msg 1
            val batch1 =
                listOf(
                    MessageModel(
                        id = 2L,
                        chatId = 10L,
                        senderName = "Alice",
                        text = "Here is the doc",
                        time = "10:02",
                        isOutbound = false,
                        status = MessageStatus.READ,
                        mediaType = MediaType.DOCUMENT,
                        mediaFileId = 555,
                    ),
                    MessageModel(
                        id = 1L,
                        chatId = 10L,
                        senderName = "Alice",
                        text = "Oldest message 1",
                        time = "10:01",
                        isOutbound = false,
                        status = MessageStatus.READ,
                    ),
                )

            val result =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 10L,
                    chatTitle = "Stream & Media",
                    options =
                        ChatExportOptions(
                            includeText = true,
                            includePhotos = true,
                            includeDocuments = true,
                            includeVideos = false,
                            includeGifs = false,
                            includeVoice = false,
                        ),
                    batchProducer = { onBatch ->
                        onBatch(batch0)
                        onBatch(batch1)
                    },
                    fileDownloader = { fileId -> if (fileId == 555) docFile.absolutePath else null },
                )

            assertTrue("Streaming export failed: ${result.exceptionOrNull()}", result.isSuccess)
            val exportDir = result.getOrNull()!!

            val jsonText = File(exportDir, "messages.json").readText()
            assertTrue(jsonText.contains("\"messageCount\": 4"))
            val idx1 = jsonText.indexOf("Oldest message 1")
            val idx2 = jsonText.indexOf("Here is the doc")
            val idx3 = jsonText.indexOf("Photo caption & <tag>")
            val idx4 = jsonText.indexOf("Newest message \\\"4\\\"")
            assertTrue("JSON messages must be oldest-first", idx1 in 0 until idx2 && idx2 < idx3 && idx3 < idx4)
            assertTrue(jsonText.contains("\"localRelativePath\": \"images/msg_3_"))
            assertTrue(jsonText.contains("\"localRelativePath\": \"files/msg_2_"))

            val htmlText = File(exportDir, "messages.html").readText()
            assertTrue(htmlText.contains("4 Messages"))
            assertTrue(htmlText.indexOf("Oldest message 1") < htmlText.indexOf("Newest message"))
            assertTrue(htmlText.contains("images/msg_3_"))
            assertTrue(htmlText.contains("files/msg_2_"))

            val txtText = File(exportDir, "messages.txt").readText()
            assertTrue(txtText.contains("Total Messages: 4"))
            assertTrue(txtText.indexOf("Oldest message 1") < txtText.indexOf("Newest message"))
            assertTrue(txtText.contains("[Attached PHOTO: images/msg_3_"))
            assertTrue(txtText.contains("[Attached DOCUMENT: files/msg_2_"))

            assertNoStagingLeftovers()
        }

    @Test
    fun testExportChatStreaming_tenThousandMessagesConstantBatchAndValidOutputs() =
        runBlocking {
            val totalMessages = 10_000
            val batchSize = 100
            val payload = "p".repeat(1_024)
            var lastFlushed = 0

            val result =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 777L,
                    chatTitle = "10k Streaming Manager",
                    options =
                        ChatExportOptions(
                            includeText = true,
                            includePhotos = false,
                            includeGifs = false,
                            includeVideos = false,
                            includeVoice = false,
                            includeDocuments = false,
                        ),
                    batchProducer = { onBatch ->
                        // Emit 100 batches of 100 messages newest-first (10000 down to 1)
                        var currentId = totalMessages
                        while (currentId > 0) {
                            val count = minOf(batchSize, currentId)
                            val batch =
                                (0 until count).map { offset ->
                                    val id = currentId - offset
                                    MessageModel(
                                        id = id.toLong(),
                                        chatId = 777L,
                                        senderName = "User$id",
                                        text = "Payload#$id:$payload",
                                        time = "10:00",
                                        isOutbound = id % 2 == 0,
                                        status = MessageStatus.READ,
                                    )
                                }
                            onBatch(batch)
                            currentId -= count
                        }
                    },
                    onProgress = { progress ->
                        if (progress.stage == ExportStage.GENERATING_FILES && progress.messagesProcessed > 0) {
                            lastFlushed = progress.messagesProcessed
                        }
                    },
                )

            assertTrue("10k manager streaming export failed: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals(totalMessages, lastFlushed)
            val exportDir = result.getOrNull()!!

            val jsonFile = File(exportDir, "messages.json")
            val htmlFile = File(exportDir, "messages.html")
            val txtFile = File(exportDir, "messages.txt")
            assertTrue(jsonFile.length() > 10_000_000L)
            assertTrue(htmlFile.length() > 10_000_000L)
            assertTrue(txtFile.length() > 10_000_000L)

            val jsonHead = jsonFile.bufferedReader().use { r -> (1..20).mapNotNull { r.readLine() }.joinToString("\n") }
            assertTrue(jsonHead.contains("\"messageCount\": 10000"))
            assertTrue("First JSON message should be oldest id 1", jsonHead.contains("\"id\": 1"))
            assertNoStagingLeftovers()
        }

    @Test
    fun testExportChatStreaming_cancellationCleansStagingAndPartialExportDir(): Unit =
        runBlocking {
            val stages = mutableListOf<ExportStage>()
            var exportResult: Result<File>? = null
            val job =
                launch {
                    exportResult =
                        ChatExportManager.exportChatStreaming(
                            context = mockContext,
                            chatId = 808L,
                            chatTitle = "CancelledStream",
                            options = ChatExportOptions(includeText = true, includePhotos = false),
                            batchProducer = { onBatch ->
                                onBatch(
                                    listOf(
                                        MessageModel(
                                            id = 1L,
                                            chatId = 808L,
                                            senderName = "Alice",
                                            text = "First",
                                            time = "10:00",
                                            isOutbound = false,
                                        ),
                                    ),
                                )
                                cancel("User cancelled mid-batch")
                            },
                            onProgress = { progress -> stages.add(progress.stage) },
                        )
                }
            job.join()

            assertTrue(job.isCancelled)
            assertTrue("Expected CANCELLED stage, got $stages", stages.contains(ExportStage.CANCELLED))
            if (exportResult != null) {
                assertTrue(exportResult!!.isFailure)
                assertTrue(exportResult!!.exceptionOrNull() is CancellationException)
            }
            assertNoStagingLeftovers()

            val exportsRoot = StorageManager.getExportDirectory(mockContext, StorageLocationType.INTERNAL)
            val leftovers = exportsRoot.listFiles()?.filter { it.name.startsWith("CancelledStream_") }.orEmpty()
            assertTrue("Partial export directory must be deleted on cancel: $leftovers", leftovers.isEmpty())
        }

    @Test
    fun testExportChatStreaming_lowCacheSpaceFailsWithClearMessage() =
        runBlocking {
            ExportStagingConfig.availableSpaceProvider = { 64L * 1024L }
            val result =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 909L,
                    chatTitle = "LowSpaceManager",
                    options = ChatExportOptions(),
                    batchProducer = { _ -> },
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Insufficient cache storage space"))
            assertNoStagingLeftovers()
        }

    @Test
    fun testExportChat_andExportChatStreaming_produceIdenticalOutputs() =
        runBlocking {
            val photoFile = tempFolder.newFile("parity_photo.jpg").apply { writeText("photo-bytes") }
            val docFile = tempFolder.newFile("parity_doc.pdf").apply { writeText("doc-bytes") }
            val audioFile = tempFolder.newFile("parity_voice.ogg").apply { writeText("audio-bytes") }
            val chronologicalMessages = buildParityMessages(photoFile, audioFile)
            val options =
                ChatExportOptions(
                    includeText = true,
                    includePhotos = true,
                    includeGifs = false,
                    includeVideos = false,
                    includeVoice = true,
                    includeDocuments = true,
                    targetStorageType = StorageLocationType.INTERNAL,
                )

            val bufferedRoot = tempFolder.newFolder("BufferedExports")
            `when`(mockContext.getExternalFilesDir(null)).thenReturn(bufferedRoot)
            `when`(mockContext.filesDir).thenReturn(bufferedRoot)

            val bufferedResult =
                ChatExportManager.exportChat(
                    context = mockContext,
                    chatId = 55L,
                    chatTitle = "Parity \"Test\" & <Chat>",
                    messages = chronologicalMessages,
                    options = options,
                    fileDownloader = { fileId -> if (fileId == 404) docFile.absolutePath else null },
                )

            val streamingRoot = tempFolder.newFolder("StreamingExports")
            `when`(mockContext.getExternalFilesDir(null)).thenReturn(streamingRoot)
            `when`(mockContext.filesDir).thenReturn(streamingRoot)

            val newestFirst = chronologicalMessages.asReversed()
            val streamingResult =
                ChatExportManager.exportChatStreaming(
                    context = mockContext,
                    chatId = 55L,
                    chatTitle = "Parity \"Test\" & <Chat>",
                    options = options,
                    batchProducer = { onBatch ->
                        onBatch(newestFirst.subList(0, 2))
                        onBatch(newestFirst.subList(2, newestFirst.size))
                    },
                    fileDownloader = { fileId -> if (fileId == 404) docFile.absolutePath else null },
                )

            assertTrue("Buffered export failed: ${bufferedResult.exceptionOrNull()}", bufferedResult.isSuccess)
            assertTrue("Streaming export failed: ${streamingResult.exceptionOrNull()}", streamingResult.isSuccess)

            val bufferedDir = bufferedResult.getOrNull()!!
            val streamingDir = streamingResult.getOrNull()!!

            val humanDateRegex = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""")
            val isoDateRegex = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z""")

            assertEquals(
                File(bufferedDir, "messages.html").readText().replace(humanDateRegex, "<EXPORT_DATE>"),
                File(streamingDir, "messages.html").readText().replace(humanDateRegex, "<EXPORT_DATE>"),
            )
            assertEquals(
                File(bufferedDir, "messages.txt").readText().replace(humanDateRegex, "<EXPORT_DATE>"),
                File(streamingDir, "messages.txt").readText().replace(humanDateRegex, "<EXPORT_DATE>"),
            )
            assertEquals(
                File(bufferedDir, "messages.json").readText().replace(isoDateRegex, "<EXPORT_DATE>"),
                File(streamingDir, "messages.json").readText().replace(isoDateRegex, "<EXPORT_DATE>"),
            )
            assertNoStagingLeftovers()
        }

    private fun buildParityMessages(
        photoFile: File,
        audioFile: File,
    ): List<MessageModel> =
        listOf(
            MessageModel(
                id = 1L,
                chatId = 55L,
                senderName = "Alice & <Co>",
                text = "Line 1\n\"Quoted\" & 'single' \\ slash\t<script>",
                time = "09:00",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.NONE,
            ),
            MessageModel(
                id = 2L,
                chatId = 55L,
                senderName = "You",
                text = "Photo caption",
                time = "09:01",
                isOutbound = true,
                status = MessageStatus.READ,
                mediaType = MediaType.PHOTO,
                mediaFilePath = photoFile.absolutePath,
            ),
            MessageModel(
                id = 3L,
                chatId = 55L,
                senderName = "Bob",
                text = "",
                time = "09:02",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.VOICE,
                mediaFilePath = audioFile.absolutePath,
            ),
            MessageModel(
                id = 4L,
                chatId = 55L,
                senderName = "Alice & <Co>",
                text = "Attached report",
                time = "09:03",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.DOCUMENT,
                mediaFileId = 404,
            ),
        )

    private fun assertNoStagingLeftovers() {
        val leftovers = cacheDir.listFiles()?.filter { it.name.startsWith("chat_export_mgr_") }.orEmpty()
        assertFalse("Staging folders must be cleaned up: $leftovers", leftovers.isNotEmpty())
    }
}
