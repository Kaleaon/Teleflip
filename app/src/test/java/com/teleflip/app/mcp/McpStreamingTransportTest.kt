package com.teleflip.app.mcp

import com.teleflip.app.json.JsonValue
import com.teleflip.app.mcp.tools.MAX_AUDIO_BYTES
import com.teleflip.app.mcp.tools.MAX_IMAGE_BYTES
import com.teleflip.app.mcp.tools.describeImageFile
import com.teleflip.app.mcp.tools.speakTextToFile
import com.teleflip.app.mcp.tools.transcribeAudioFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

class McpStreamingTransportTest {
    private val config = McpConfig("https://example.com", "token-1", true)

    @Test
    fun testWriteTranscribeToolsCallMatchesLegacyWireFormatByteForByte() {
        val sizes = listOf(0, 1, 2, 3, 4, 15, 16 * 1024 + 5)
        val languages = listOf("en", null, "", "pt-BR")
        for (size in sizes) {
            val raw = ByteArray(size) { (it * 31 + 7).toByte() }
            val b64 = Base64.getEncoder().encodeToString(raw)
            for (language in languages) {
                val languagePart = if (language.isNullOrBlank()) "" else ""","language":"$language""""
                val expected =
                    """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":""" +
                        """{"name":"transcribe_audio","arguments":{"audio_base64":"$b64","mime_type":"audio/mp4"$languagePart}}}"""
                val out = ByteArrayOutputStream()
                writeTranscribeToolsCall(out, 2, ByteArrayInputStream(raw), "audio/mp4", language)
                assertEquals(
                    "Mismatch for size=$size language=$language",
                    expected,
                    out.toString(Charsets.UTF_8.name()),
                )
            }
        }
    }

    @Test
    fun testWriteDescribeToolsCallMatchesLegacyWireFormatByteForByte() {
        val sizes = listOf(0, 1, 2, 3, 4, 16 * 1024 + 2)
        for (size in sizes) {
            val raw = ByteArray(size) { (it * 17 + 3).toByte() }
            val b64 = Base64.getEncoder().encodeToString(raw)
            val expected =
                """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":""" +
                    """{"name":"describe_image","arguments":{"image_base64":"$b64","mime_type":"image/jpeg"}}}"""
            val out = ByteArrayOutputStream()
            writeDescribeToolsCall(out, 2, ByteArrayInputStream(raw), "image/jpeg")
            assertEquals(
                "Mismatch for size=$size",
                expected,
                out.toString(Charsets.UTF_8.name()),
            )
        }
    }

    @Test
    fun testHttpUrlConnectionTransportUsesFixedLengthForPostAndChunkedForPostStream() {
        runBlocking {
            val postConn = SpyHttpUrlConnection(responseCode = 200, responseBody = """{"ok":true}""")
            val streamConn = SpyHttpUrlConnection(responseCode = 200, responseBody = """{"ok":true}""")
            val connections = ArrayDeque(listOf(postConn, streamConn))
            val transport = HttpUrlConnectionTransport { connections.removeFirst() }

            val postBody = """{"jsonrpc":"2.0","id":1,"method":"initialize"}"""
            transport.post("https://example.com/mcp", mapOf("Content-Type" to "application/json"), postBody)
            assertEquals(postBody.toByteArray(Charsets.UTF_8).size, postConn.fixedLengthSet)
            assertEquals(-1, postConn.chunkLengthSet)
            assertTrue(postConn.disconnected)

            transport.postStream("https://example.com/mcp", mapOf("Content-Type" to "application/json")) { out ->
                out.write("streamed".toByteArray(Charsets.UTF_8))
            }
            assertEquals(MCP_CHUNK_SIZE_BYTES, streamConn.chunkLengthSet)
            assertEquals(-1, streamConn.fixedLengthSet)
            assertEquals("streamed", streamConn.writtenOutput.toString(Charsets.UTF_8.name()))
            assertTrue(streamConn.disconnected)
        }
    }

    @Test
    fun testHttpResponseAtExact4MiBCapSucceeds() {
        runBlocking {
            val exactBody = ByteArray(MCP_MAX_RESPONSE_BYTES) { 'a'.code.toByte() }
            val conn =
                SpyHttpUrlConnection(
                    responseCode = 200,
                    responseStream = ByteArrayInputStream(exactBody),
                )
            val transport = HttpUrlConnectionTransport { conn }
            val response = transport.post("https://example.com/mcp", emptyMap(), "{}")
            assertEquals(MCP_MAX_RESPONSE_BYTES, response.body.length)
            assertTrue(conn.disconnected)
        }
    }

    @Test
    fun testOversizedHttpResponseReturnsProtocolFailureWithoutReadingFullStream() {
        runBlocking {
            val audioFile =
                File.createTempFile("voice_cap", ".m4a").apply {
                    deleteOnExit()
                    writeBytes("x".toByteArray())
                }
            val totalStreamBytes = MCP_MAX_RESPONSE_BYTES + 2 * 1024 * 1024
            val countingStream = RepeatingCountingInputStream(totalStreamBytes)
            val connections =
                ArrayDeque(
                    listOf(
                        SpyHttpUrlConnection(200, initializeResponse().body, mapOf("Mcp-Session-Id" to listOf("sess-1"))),
                        SpyHttpUrlConnection(200, ""),
                        SpyHttpUrlConnection(200, responseStream = countingStream),
                    ),
                )
            val transport = HttpUrlConnectionTransport { connections.removeFirst() }
            val outcome = McpClient(transport, config).transcribeAudioFile(audioFile, "audio/mp4", "en")
            val failure = (outcome as TranscribeOutcome.Failure).failure
            assertTrue("Expected McpFailure.Protocol, got $failure", failure is McpFailure.Protocol)
            assertTrue(
                "Expected reader to stop near 4 MiB cap, but read ${countingStream.bytesRead} bytes",
                countingStream.bytesRead <= MCP_MAX_RESPONSE_BYTES + 1,
            )
        }
    }

    @Test
    fun testOversizedContentLengthHeaderRejectsBeforeReadingStream() {
        runBlocking {
            val audioFile =
                File.createTempFile("voice_content_len", ".m4a").apply {
                    deleteOnExit()
                    writeBytes("x".toByteArray())
                }
            val countingStream = RepeatingCountingInputStream(MCP_MAX_RESPONSE_BYTES + 1024)
            val connections =
                ArrayDeque(
                    listOf(
                        SpyHttpUrlConnection(200, initializeResponse().body),
                        SpyHttpUrlConnection(200, ""),
                        SpyHttpUrlConnection(
                            responseCode = 200,
                            responseStream = countingStream,
                            declaredContentLength = MCP_MAX_RESPONSE_BYTES.toLong() + 1L,
                        ),
                    ),
                )
            val transport = HttpUrlConnectionTransport { connections.removeFirst() }
            val outcome = McpClient(transport, config).transcribeAudioFile(audioFile, "audio/mp4", "en")
            assertTrue((outcome as TranscribeOutcome.Failure).failure is McpFailure.Protocol)
            assertEquals(0, countingStream.bytesRead)
        }
    }

    @Test
    fun testFailedInitializePerformsNoAudioFileIo() {
        runBlocking {
            val transport = FakeMcpTransport { McpHttpResponse(404, emptyMap(), "not found") }
            val missingFile = File("/no/such/recording_should_not_be_opened.m4a")
            val outcome = McpClient(transport, config).transcribeAudioFile(missingFile, "audio/mp4", "en")
            val failure = (outcome as TranscribeOutcome.Failure).failure
            assertTrue("Expected initialize Protocol failure, got $failure", failure is McpFailure.Protocol)
            assertEquals(1, transport.requests.size)
        }
    }

    @Test
    fun testFiveMiBAudioUploadStreamsWithoutBufferingFullPayloadInMemory() {
        runBlocking {
            val file = File.createTempFile("voice_5mb", ".m4a")
            file.deleteOnExit()
            file.outputStream().use { out ->
                val chunk = ByteArray(64 * 1024) { (it and 0xFF).toByte() }
                var remaining = MAX_AUDIO_BYTES
                while (remaining > 0L) {
                    val toWrite = minOf(chunk.size.toLong(), remaining).toInt()
                    out.write(chunk, 0, toWrite)
                    remaining -= toWrite
                }
            }

            val transport = CountingStreamingTransport(transcribeSuccessResponse("five megabytes"))
            val client = McpClient(transport, config)

            val allocatedBefore = currentThreadAllocatedBytes()
            val outcome = transcribeAudioFile(client, file, "en")
            val allocatedAfter = currentThreadAllocatedBytes()

            assertEquals("five megabytes", (outcome as TranscribeOutcome.Success).result.transcript)
            assertEquals(2, transport.postCount)
            assertEquals(1, transport.postStreamCount)

            val expectedBase64Len = ((MAX_AUDIO_BYTES + 2L) / 3L) * 4L
            val expectedPrefix =
                """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":""" +
                    """{"name":"transcribe_audio","arguments":{"audio_base64":""""
            val expectedSuffix = """","mime_type":"audio/mp4","language":"en"}}}"""
            assertEquals(
                expectedPrefix.length + expectedBase64Len + expectedSuffix.length,
                transport.streamedByteCount,
            )
            assertTrue(transport.streamPrefix.startsWith(expectedPrefix))
            assertTrue(transport.streamSuffix.endsWith(expectedSuffix))

            if (allocatedBefore >= 0L && allocatedAfter >= 0L) {
                val allocatedBytes = allocatedAfter - allocatedBefore
                assertTrue(
                    "Expected < 2 MiB heap allocation during 5 MiB streaming upload, but allocated $allocatedBytes bytes",
                    allocatedBytes < TWO_MIB,
                )
            }
        }
    }

    @Test
    fun testOneMiBImageUploadStreamsWithoutBufferingFullPayloadInMemory() {
        runBlocking {
            val imageBytes = ByteArray(MAX_IMAGE_BYTES.toInt()) { (it * 13).toByte() }
            val transport = CountingStreamingTransport(describeSuccessResponse("a crisp photo"))
            val client = McpClient(transport, config)

            val allocatedBefore = currentThreadAllocatedBytes()
            val outcome = client.describeImage(imageBytes, "image/jpeg")
            val allocatedAfter = currentThreadAllocatedBytes()

            assertEquals("a crisp photo", (outcome as VisionOutcome.Success).result.description)
            assertEquals(2, transport.postCount)
            assertEquals(1, transport.postStreamCount)

            val expectedBase64Len = ((MAX_IMAGE_BYTES + 2L) / 3L) * 4L
            val expectedPrefix =
                """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":""" +
                    """{"name":"describe_image","arguments":{"image_base64":""""
            val expectedSuffix = """","mime_type":"image/jpeg"}}}"""
            assertEquals(
                expectedPrefix.length + expectedBase64Len + expectedSuffix.length,
                transport.streamedByteCount,
            )
            assertTrue(transport.streamPrefix.startsWith(expectedPrefix))
            assertTrue(transport.streamSuffix.endsWith(expectedSuffix))

            if (allocatedBefore >= 0L && allocatedAfter >= 0L) {
                val allocatedBytes = allocatedAfter - allocatedBefore
                assertTrue(
                    "Expected < 2 MiB heap allocation during 1 MiB streaming upload, but allocated $allocatedBytes bytes",
                    allocatedBytes < TWO_MIB,
                )
            }
        }
    }

    @Test
    fun testJsonParserHandlesEscapesUnescapedStringsAndLargeTtsReply() {
        val rawWav = ByteArray(512 * 1024) { (it * 7).toByte() }
        val response = speakSuccessResponse(rawWav, 4.25)
        val parsed = McpJsonRpc.parseResponse(response.body) as McpResponse.Success
        val content = (parsed.result as JsonValue.JsonObject).entries["content"] as JsonValue.JsonArray
        val textBlock = content.items.single() as JsonValue.JsonObject
        val innerText = (textBlock.entries["text"] as JsonValue.JsonString).value
        assertTrue(innerText.contains(Base64.getEncoder().encodeToString(rawWav)))

        val escapedJson = """{"jsonrpc":"2.0","id":1,"result":{"msg":"line1\n\"quoted\"\\slash\u0041"}}"""
        val escapedParsed = McpJsonRpc.parseResponse(escapedJson) as McpResponse.Success
        val resultObj = escapedParsed.result as JsonValue.JsonObject
        assertEquals(
            JsonValue.JsonString("line1\n\"quoted\"\\slashA"),
            resultObj.entries["msg"],
        )
    }

    @Test
    fun testOutOfMemoryErrorReturnsToolErrorAcrossBoundaries() {
        runBlocking {
            val oomTransport =
                object : McpTransport {
                    override suspend fun post(
                        url: String,
                        headers: Map<String, String>,
                        body: String,
                    ): McpHttpResponse = throw OutOfMemoryError("simulated oom")
                }
            val client = McpClient(oomTransport, config)

            val audioFile =
                File.createTempFile("voice_oom", ".m4a").apply {
                    deleteOnExit()
                    writeBytes("abc".toByteArray())
                }
            val photoFile =
                File.createTempFile("photo_oom", ".jpg").apply {
                    deleteOnExit()
                    writeBytes("abc".toByteArray())
                }

            val sttFileOutcome = transcribeAudioFile(client, audioFile, "en") as TranscribeOutcome.Failure
            assertTrue(sttFileOutcome.failure is McpFailure.ToolError)
            val visionPrepareOutcome =
                describeImageFile(client, photoFile) { throw OutOfMemoryError("prepare oom") } as VisionOutcome.Failure
            assertTrue(visionPrepareOutcome.failure is McpFailure.ToolError)
            val visionSendOutcome =
                describeImageFile(client, photoFile) { "abc".toByteArray() } as VisionOutcome.Failure
            assertTrue(visionSendOutcome.failure is McpFailure.ToolError)
            val ttsFile = File.createTempFile("tts_oom", ".wav").apply { deleteOnExit() }
            val ttsFileOutcome = speakTextToFile(client, "hello", ttsFile) as TtsFileOutcome.Failure
            assertTrue(ttsFileOutcome.failure is McpFailure.ToolError)
            val translateOutcome = client.translateText("hola") as TranslationOutcome.Failure
            assertTrue(translateOutcome.failure is McpFailure.ToolError)
            val summarizeOutcome = client.summarizeText("long text") as SummarizeOutcome.Failure
            assertTrue(summarizeOutcome.failure is McpFailure.ToolError)
        }
    }

    @Test
    fun testUnreadableAudioFileAfterHandshakeReturnsToolError() {
        runBlocking {
            val transport = successTransport()
            val missingFile = File("/no/such/vanished_recording.m4a")
            val outcome = McpClient(transport, config).transcribeAudioFile(missingFile, "audio/mp4", "en")
            assertEquals(
                TranscribeOutcome.Failure(McpFailure.ToolError("Could not read the recording")),
                outcome,
            )
            // Handshake completed (initialize + notifications/initialized), but tools/call was never sent.
            assertEquals(2, transport.requests.size)
        }
    }

    @Test(expected = McpProtocolException::class)
    fun testJsonParserRejectsControlCharInEscapedString() {
        McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{"msg":"ok\n""" + "\u0001" + """"}}""")
    }

    @Test(expected = McpProtocolException::class)
    fun testJsonParserRejectsUnterminatedEscapedString() {
        McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{"msg":"ok\n""")
    }

    @Test
    fun testFourMiBSpeakResponseStreamsToDiskUnderTwoMiBAllocation() {
        runBlocking {
            val rawWavSize = 2_900_000
            val responseFile = File.createTempFile("speak_4mb_resp", ".json").apply { deleteOnExit() }
            val outputFile = File.createTempFile("speak_4mb_out", ".wav").apply { deleteOnExit() }
            writeLargeSpeakResponseJson(responseFile, rawWavSize)
            assertTrue(
                "Expected fixture near 4 MiB cap, got ${responseFile.length()} bytes",
                responseFile.length() in (3_800_000L..MCP_MAX_RESPONSE_BYTES.toLong()),
            )

            FileInputStream(responseFile).use { respStream ->
                val connections =
                    ArrayDeque(
                        listOf(
                            SpyHttpUrlConnection(200, initializeResponse().body, mapOf("Mcp-Session-Id" to listOf("sess-1"))),
                            SpyHttpUrlConnection(200, ""),
                            SpyHttpUrlConnection(200, responseStream = respStream),
                        ),
                    )
                val client = McpClient(HttpUrlConnectionTransport { connections.removeFirst() }, config)

                val allocatedBefore = currentThreadAllocatedBytes()
                val outcome = speakTextToFile(client, "Read this message aloud", outputFile)
                val allocatedAfter = currentThreadAllocatedBytes()

                val success = outcome as TtsFileOutcome.Success
                assertEquals(outputFile, success.result.file)
                assertEquals("audio/wav", success.result.mimeType)
                assertEquals(12.5, success.result.durationSeconds!!, 0.001)
                assertEquals(rawWavSize.toLong(), success.result.bytesWritten)
                assertEquals(rawWavSize.toLong(), outputFile.length())

                FileInputStream(outputFile).use { actualIn ->
                    val buf = ByteArray(16 * 1024)
                    var offset = 0
                    while (true) {
                        val read = actualIn.read(buf)
                        if (read == -1) break
                        for (i in 0 until read) {
                            val expectedByte = deterministicAudioByte(offset + i)
                            assertEquals("Byte mismatch at offset ${offset + i}", expectedByte, buf[i])
                        }
                        offset += read
                    }
                    assertEquals(rawWavSize, offset)
                }

                if (allocatedBefore >= 0L && allocatedAfter >= 0L) {
                    val allocatedBytes = allocatedAfter - allocatedBefore
                    assertTrue(
                        "Expected < 2 MiB heap allocation during 4 MiB speak_text stream, but allocated $allocatedBytes bytes",
                        allocatedBytes < TWO_MIB,
                    )
                }
            }
        }
    }

    @Test
    fun testSpeakTextToFileOversizedResponseStopsAtCapAndDeletesPartialFile() {
        runBlocking {
            val prefix =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"{\"audio_base64\":\""""
            val countingStream = PrefixedRepeatingCountingInputStream(prefix, 'A'.code.toByte(), MCP_MAX_RESPONSE_BYTES + 1024 * 1024)
            val outputFile = File.createTempFile("speak_oversized", ".wav").apply { deleteOnExit() }
            val connections =
                ArrayDeque(
                    listOf(
                        SpyHttpUrlConnection(200, initializeResponse().body),
                        SpyHttpUrlConnection(200, ""),
                        SpyHttpUrlConnection(200, responseStream = countingStream),
                    ),
                )
            val client = McpClient(HttpUrlConnectionTransport { connections.removeFirst() }, config)
            val outcome = client.speakTextToFile("hello", outputFile)
            val failure = (outcome as TtsFileOutcome.Failure).failure
            assertTrue("Expected McpFailure.Protocol, got $failure", failure is McpFailure.Protocol)
            assertTrue(
                "Expected reader to stop near 4 MiB cap, but read ${countingStream.bytesRead} bytes",
                countingStream.bytesRead <= MCP_MAX_RESPONSE_BYTES + 1,
            )
            assertFalse("Partial WAV file should be deleted on oversized response", outputFile.exists())
        }
    }

    @Test
    fun testSpeakTextToFileOversizedContentLengthDeletesPartialFile() {
        runBlocking {
            val countingStream = RepeatingCountingInputStream(MCP_MAX_RESPONSE_BYTES + 1024)
            val outputFile = File.createTempFile("speak_content_len", ".wav").apply { deleteOnExit() }
            val connections =
                ArrayDeque(
                    listOf(
                        SpyHttpUrlConnection(200, initializeResponse().body),
                        SpyHttpUrlConnection(200, ""),
                        SpyHttpUrlConnection(
                            responseCode = 200,
                            responseStream = countingStream,
                            declaredContentLength = MCP_MAX_RESPONSE_BYTES.toLong() + 1L,
                        ),
                    ),
                )
            val client = McpClient(HttpUrlConnectionTransport { connections.removeFirst() }, config)
            val outcome = client.speakTextToFile("hello", outputFile)
            assertTrue((outcome as TtsFileOutcome.Failure).failure is McpFailure.Protocol)
            assertEquals(0, countingStream.bytesRead)
            assertFalse(outputFile.exists())
        }
    }

    @Test
    fun testSpeakTextToFileInvalidBase64MidStreamDeletesPartialFile() {
        runBlocking {
            val badBody =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"{\"audio_base64\":\"QUJDREVG!!!bad\"}"}]}}"""
            val outputFile = File.createTempFile("speak_bad_b64", ".wav").apply { deleteOnExit() }
            val connections =
                ArrayDeque(
                    listOf(
                        SpyHttpUrlConnection(200, initializeResponse().body),
                        SpyHttpUrlConnection(200, ""),
                        SpyHttpUrlConnection(200, badBody),
                    ),
                )
            val client = McpClient(HttpUrlConnectionTransport { connections.removeFirst() }, config)
            val outcome = client.speakTextToFile("hello", outputFile)
            assertTrue((outcome as TtsFileOutcome.Failure).failure is McpFailure.Protocol)
            assertFalse("Partial WAV file should be deleted on invalid Base64", outputFile.exists())
        }
    }

    @Test
    fun testSpeakTextToFileMidStreamIoExceptionDeletesPartialFile() {
        runBlocking {
            val partialPrefix =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"{\"audio_base64\":\"QUJDREVG"""
            val failingStream = FailingAfterPrefixInputStream(partialPrefix, IOException("connection reset"))
            val outputFile = File.createTempFile("speak_io_err", ".wav").apply { deleteOnExit() }
            val connections =
                ArrayDeque(
                    listOf(
                        SpyHttpUrlConnection(200, initializeResponse().body),
                        SpyHttpUrlConnection(200, ""),
                        SpyHttpUrlConnection(200, responseStream = failingStream),
                    ),
                )
            val client = McpClient(HttpUrlConnectionTransport { connections.removeFirst() }, config)
            val outcome = client.speakTextToFile("hello", outputFile)
            assertEquals(TtsFileOutcome.Failure(McpFailure.Unreachable), outcome)
            assertFalse("Partial WAV file should be deleted on mid-stream IO error", outputFile.exists())
        }
    }

    @Test
    fun testSpeakTextToFileCancellationMidStreamDeletesPartialFile() {
        runBlocking {
            val partialPrefix =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"{\"audio_base64\":\"QUJDREVG"""
            val cancellingStream = FailingAfterPrefixInputStream(partialPrefix, CancellationException("cancelled"))
            val outputFile = File.createTempFile("speak_cancel", ".wav").apply { deleteOnExit() }
            val connections =
                ArrayDeque(
                    listOf(
                        SpyHttpUrlConnection(200, initializeResponse().body),
                        SpyHttpUrlConnection(200, ""),
                        SpyHttpUrlConnection(200, responseStream = cancellingStream),
                    ),
                )
            val client = McpClient(HttpUrlConnectionTransport { connections.removeFirst() }, config)
            try {
                client.speakTextToFile("hello", outputFile)
                fail("Expected CancellationException to propagate")
            } catch (expected: CancellationException) {
                assertFalse("Partial WAV file should be deleted on cancellation", outputFile.exists())
            }
        }
    }

    @Test
    fun testSpeakTextToFileUnwritablePathReturnsToolError() {
        runBlocking {
            val dir =
                File.createTempFile("speak_dir", "").apply {
                    delete()
                    mkdirs()
                    deleteOnExit()
                }
            val transport = successTransport()
            val outcome = McpClient(transport, config).speakTextToFile("hello", dir)
            val failure = (outcome as TtsFileOutcome.Failure).failure
            assertTrue("Expected McpFailure.ToolError, got $failure", failure is McpFailure.ToolError)
            // Handshake completed, but tools/call was never sent because the file could not be opened.
            assertEquals(2, transport.requests.size)
        }
    }

    private fun deterministicAudioByte(index: Int): Byte = ((index * 31 + 17) and 0xFF).toByte()

    private fun writeLargeSpeakResponseJson(
        targetFile: File,
        rawWavSize: Int,
    ) {
        val prefix =
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"{\"audio_base64\":\""""
        val suffix = """\",\"mime_type\":\"audio/wav\",\"duration_seconds\":12.5}"}]}}"""
        targetFile.outputStream().use { fileOut ->
            fileOut.write(prefix.toByteArray(Charsets.UTF_8))
            val b64Out = Base64.getEncoder().wrap(NonClosingTestOutputStream(fileOut))
            val chunk = ByteArray(16 * 1024)
            var offset = 0
            while (offset < rawWavSize) {
                val count = minOf(chunk.size, rawWavSize - offset)
                for (i in 0 until count) {
                    chunk[i] = deterministicAudioByte(offset + i)
                }
                b64Out.write(chunk, 0, count)
                offset += count
            }
            b64Out.close()
            fileOut.write(suffix.toByteArray(Charsets.UTF_8))
        }
    }

    private fun currentThreadAllocatedBytes(): Long =
        try {
            val factory = Class.forName("java.lang.management.ManagementFactory")
            val bean = factory.getMethod("getThreadMXBean").invoke(null)
            val sunBeanClass = Class.forName("com.sun.management.ThreadMXBean")
            if (sunBeanClass.isInstance(bean)) {
                val supported = sunBeanClass.getMethod("isThreadAllocatedMemorySupported").invoke(bean) as Boolean
                if (supported) {
                    val threadId = Thread.currentThread().id
                    sunBeanClass.getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType).invoke(bean, threadId) as Long
                } else {
                    -1L
                }
            } else {
                -1L
            }
        } catch (ignored: ReflectiveOperationException) {
            -1L
        }

    private class CountingStreamingTransport(
        private val toolCallResponse: McpHttpResponse,
    ) : McpTransport {
        var postCount = 0
        var postStreamCount = 0
        var streamedByteCount = 0L
        var streamPrefix = ""
        var streamSuffix = ""

        override suspend fun post(
            url: String,
            headers: Map<String, String>,
            body: String,
        ): McpHttpResponse {
            postCount++
            return when {
                body.contains("\"method\":\"initialize\"") -> initializeResponse()
                body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                else -> throw AssertionError("Expected streaming postStream for tools/call, not buffered post")
            }
        }

        override suspend fun postStream(
            url: String,
            headers: Map<String, String>,
            writeBody: (OutputStream) -> Unit,
        ): McpHttpResponse {
            postStreamCount++
            val capture = EdgeCapturingCountingOutputStream(edgeLimit = 256)
            writeBody(capture)
            streamedByteCount = capture.totalBytes
            streamPrefix = capture.prefixUtf8()
            streamSuffix = capture.suffixUtf8()
            return toolCallResponse
        }
    }

    private class EdgeCapturingCountingOutputStream(
        private val edgeLimit: Int,
    ) : OutputStream() {
        var totalBytes: Long = 0L
        private val prefix = ByteArrayOutputStream(edgeLimit)
        private val suffixRing = ByteArray(edgeLimit)
        private var suffixPos = 0

        override fun write(b: Int) {
            val single = byteArrayOf(b.toByte())
            write(single, 0, 1)
        }

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            if (len <= 0) return
            val prefixSpace = edgeLimit - prefix.size()
            if (prefixSpace > 0) {
                prefix.write(b, off, minOf(prefixSpace, len))
            }
            val start = if (len > edgeLimit) off + len - edgeLimit else off
            val count = minOf(len, edgeLimit)
            for (i in 0 until count) {
                suffixRing[suffixPos] = b[start + i]
                suffixPos = (suffixPos + 1) % edgeLimit
            }
            totalBytes += len
        }

        fun prefixUtf8(): String = prefix.toString(Charsets.UTF_8.name())

        fun suffixUtf8(): String {
            val size = minOf(totalBytes, edgeLimit.toLong()).toInt()
            val out = ByteArray(size)
            val start = if (totalBytes >= edgeLimit) suffixPos else 0
            for (i in 0 until size) {
                out[i] = suffixRing[(start + i) % edgeLimit]
            }
            return String(out, Charsets.UTF_8)
        }
    }

    private class RepeatingCountingInputStream(
        private val totalBytes: Int,
    ) : InputStream() {
        var bytesRead: Int = 0

        override fun read(): Int {
            if (bytesRead >= totalBytes) return -1
            bytesRead++
            return 'x'.code
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (bytesRead >= totalBytes) return -1
            val count = minOf(len, totalBytes - bytesRead)
            java.util.Arrays.fill(b, off, off + count, 'x'.code.toByte())
            bytesRead += count
            return count
        }
    }

    private class SpyHttpUrlConnection(
        private val responseCode: Int,
        responseBody: String = "",
        private val headersMap: Map<String, List<String>> = emptyMap(),
        private val responseStream: InputStream = ByteArrayInputStream(responseBody.toByteArray(Charsets.UTF_8)),
        private val declaredContentLength: Long = -1L,
    ) : HttpURLConnection(URL("https://example.com/mcp")) {
        var fixedLengthSet: Int = -1
        var chunkLengthSet: Int = -1
        var disconnected: Boolean = false
        val writtenOutput = ByteArrayOutputStream()

        override fun setFixedLengthStreamingMode(contentLength: Int) {
            fixedLengthSet = contentLength
        }

        override fun setChunkedStreamingMode(chunklen: Int) {
            chunkLengthSet = chunklen
        }

        override fun getOutputStream(): OutputStream = writtenOutput

        override fun getResponseCode(): Int = responseCode

        override fun getContentLengthLong(): Long = declaredContentLength

        override fun getInputStream(): InputStream = responseStream

        override fun getErrorStream(): InputStream = responseStream

        override fun getHeaderFields(): Map<String, List<String>> = headersMap

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy(): Boolean = false

        override fun connect() = Unit
    }

    private class NonClosingTestOutputStream(
        private val delegate: OutputStream,
    ) : OutputStream() {
        override fun write(b: Int) = delegate.write(b)

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) = delegate.write(b, off, len)

        override fun close() = delegate.flush()
    }

    private class PrefixedRepeatingCountingInputStream(
        prefix: String,
        private val fillByte: Byte,
        private val totalBytes: Int,
    ) : InputStream() {
        private val prefixBytes = prefix.toByteArray(Charsets.UTF_8)
        var bytesRead: Int = 0

        override fun read(): Int {
            if (bytesRead >= totalBytes) return -1
            val value = if (bytesRead < prefixBytes.size) prefixBytes[bytesRead].toInt() and 0xFF else fillByte.toInt() and 0xFF
            bytesRead++
            return value
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (bytesRead >= totalBytes) return -1
            val count = minOf(len, totalBytes - bytesRead)
            for (i in 0 until count) {
                val idx = bytesRead + i
                b[off + i] = if (idx < prefixBytes.size) prefixBytes[idx] else fillByte
            }
            bytesRead += count
            return count
        }
    }

    private class FailingAfterPrefixInputStream(
        prefix: String,
        private val failure: Throwable,
    ) : InputStream() {
        private val prefixBytes = prefix.toByteArray(Charsets.UTF_8)
        private var pos = 0

        override fun read(): Int {
            if (pos < prefixBytes.size) return prefixBytes[pos++].toInt() and 0xFF
            throw failure
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (pos >= prefixBytes.size) throw failure
            val count = minOf(len, prefixBytes.size - pos)
            System.arraycopy(prefixBytes, pos, b, off, count)
            pos += count
            return count
        }
    }

    private companion object {
        const val TWO_MIB: Long = 2L * 1024L * 1024L
    }
}
