package com.teleflip.app.mcp

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Failures an MCP tool call can end in. Every one maps to a
 * plain-language line in the harness dialog — never a crash, never a
 * stack trace on screen.
 */
sealed interface McpFailure {
    /** No server is set up yet (or the saved one is disabled/invalid). */
    data object NotConfigured : McpFailure

    /** The server could not be reached at all (network down, wrong host). */
    data object Unreachable : McpFailure

    /** The server answered with a non-2xx HTTP status. */
    data class ServerError(
        val status: Int,
    ) : McpFailure

    /** The server answered, but not in usable MCP JSON-RPC. */
    data class Protocol(
        val message: String,
    ) : McpFailure

    /** The server's tool itself reported an error. */
    data class ToolError(
        val text: String,
    ) : McpFailure
}

/** The outcome of one [McpClient.transcribeAudio] call. Never throws. */
sealed interface TranscribeOutcome {
    data class Success(
        val result: SttResult,
    ) : TranscribeOutcome

    data class Failure(
        val failure: McpFailure,
    ) : TranscribeOutcome
}

/** The outcome of one [McpClient.speakText] call. Never throws. */
sealed interface TtsOutcome {
    data class Success(
        val result: TtsResult,
    ) : TtsOutcome

    data class Failure(
        val failure: McpFailure,
    ) : TtsOutcome
}

/** Metadata returned when `speak_text` streams audio directly to a file. */
data class TtsFileResult(
    val file: File,
    val mimeType: String?,
    val durationSeconds: Double?,
    val bytesWritten: Long,
)

/** The outcome of one [McpClient.speakTextToFile] call. Never throws. */
sealed interface TtsFileOutcome {
    data class Success(
        val result: TtsFileResult,
    ) : TtsFileOutcome

    data class Failure(
        val failure: McpFailure,
    ) : TtsFileOutcome
}

/** The outcome of one [McpClient.describeImage] call. Never throws. */
sealed interface VisionOutcome {
    data class Success(
        val result: VisionResult,
    ) : VisionOutcome

    data class Failure(
        val failure: McpFailure,
    ) : VisionOutcome
}

/** The outcome of one [McpClient.translateText] call. Never throws. */
sealed interface TranslationOutcome {
    data class Success(
        val result: TranslationResult,
    ) : TranslationOutcome

    data class Failure(
        val failure: McpFailure,
    ) : TranslationOutcome
}

/** The outcome of one [McpClient.summarizeText] call. Never throws. */
sealed interface SummarizeOutcome {
    data class Success(
        val result: SummaryResult,
    ) : SummarizeOutcome

    data class Failure(
        val failure: McpFailure,
    ) : SummarizeOutcome
}

/** The parsed outcome of one `tools/call` round-trip, before tool-specific parsing. */
private sealed interface ToolCallOutcome {
    data class Success(
        val result: JsonValue,
    ) : ToolCallOutcome

    data class Failure(
        val failure: McpFailure,
    ) : ToolCallOutcome
}

/** The outcome of one streaming `speak_text` round-trip. */
private sealed interface StreamSpeakOutcome {
    data class Success(
        val mimeType: String?,
        val durationSeconds: Double?,
    ) : StreamSpeakOutcome

    data class Failure(
        val failure: McpFailure,
    ) : StreamSpeakOutcome
}

/** One HTTP round-trip, transport-agnostic so tests can fake it. */
data class McpHttpResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: String,
)

/** A single POST. The caller owns the dispatcher; no thread-hopping here. */
interface McpTransport {
    suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): McpHttpResponse

    /**
     * Streaming POST that writes the JSON-RPC body directly to an [OutputStream]
     * without buffering the full payload in memory. The default implementation
     * buffers to UTF-8 and delegates to [post] so simple test fakes keep working.
     */
    suspend fun postStream(
        url: String,
        headers: Map<String, String>,
        writeBody: (OutputStream) -> Unit,
    ): McpHttpResponse {
        val buffer = ByteArrayOutputStream()
        writeBody(buffer)
        return post(url, headers, buffer.toString(Charsets.UTF_8.name()))
    }

    /**
     * POST that streams the response body through [readResponse] without
     * buffering the full reply in memory. The default implementation delegates
     * to [post] and wraps its body in a [ByteArrayInputStream] so simple test
     * fakes keep working.
     */
    suspend fun <T> postForStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        readResponse: (status: Int, headers: Map<String, String>, bodyStream: InputStream) -> T,
    ): T {
        val response = post(url, headers, body)
        return ByteArrayInputStream(response.body.toByteArray(Charsets.UTF_8)).use { stream ->
            readResponse(response.status, response.headers, stream)
        }
    }
}

/** The real transport: `HttpURLConnection`, stdlib only, no new deps. */
class HttpUrlConnectionTransport(
    private val connectionFactory: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
) : McpTransport {
    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): McpHttpResponse {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val connection = openPostConnection(url, headers)
        connection.setFixedLengthStreamingMode(bodyBytes.size)
        return executeRequest(connection) { it.write(bodyBytes) }
    }

    override suspend fun postStream(
        url: String,
        headers: Map<String, String>,
        writeBody: (OutputStream) -> Unit,
    ): McpHttpResponse {
        val connection = openPostConnection(url, headers)
        connection.setChunkedStreamingMode(CHUNK_SIZE_BYTES)
        return executeRequest(connection, writeBody)
    }

    override suspend fun <T> postForStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        readResponse: (status: Int, headers: Map<String, String>, bodyStream: InputStream) -> T,
    ): T {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val connection = openPostConnection(url, headers)
        connection.setFixedLengthStreamingMode(bodyBytes.size)
        return executeStreamingResponse(connection, { it.write(bodyBytes) }, readResponse)
    }

    private fun openPostConnection(
        url: String,
        headers: Map<String, String>,
    ): HttpURLConnection =
        connectionFactory(url).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            doInput = true
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }

    private fun executeRequest(
        connection: HttpURLConnection,
        writeBody: (OutputStream) -> Unit,
    ): McpHttpResponse {
        try {
            connection.outputStream.use { writeBody(it) }
            val status = connection.responseCode
            val contentLength = connection.contentLengthLong
            if (contentLength > MAX_RESPONSE_BYTES) {
                throw McpProtocolException(RESPONSE_TOO_LARGE_MESSAGE)
            }
            val stream = if (status in HTTP_OK until HTTP_MULTIPLE_CHOICES) connection.inputStream else connection.errorStream
            val responseBody = stream?.use { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }.orEmpty()
            val responseHeaders =
                connection.headerFields
                    .orEmpty()
                    .filterKeys { it != null }
                    .mapValues { it.value.firstOrNull().orEmpty() }
            return McpHttpResponse(status, responseHeaders, responseBody)
        } finally {
            connection.disconnect()
        }
    }

    private fun <T> executeStreamingResponse(
        connection: HttpURLConnection,
        writeBody: (OutputStream) -> Unit,
        readResponse: (status: Int, headers: Map<String, String>, bodyStream: InputStream) -> T,
    ): T {
        try {
            connection.outputStream.use { writeBody(it) }
            val status = connection.responseCode
            val contentLength = connection.contentLengthLong
            if (contentLength > MAX_RESPONSE_BYTES) {
                throw McpProtocolException(RESPONSE_TOO_LARGE_MESSAGE)
            }
            val responseHeaders =
                connection.headerFields
                    .orEmpty()
                    .filterKeys { it != null }
                    .mapValues { it.value.firstOrNull().orEmpty() }
            val rawStream =
                if (status in HTTP_OK until HTTP_MULTIPLE_CHOICES) connection.inputStream else connection.errorStream
            val boundedStream =
                if (rawStream != null) {
                    BoundedInputStream(rawStream, MAX_RESPONSE_BYTES)
                } else {
                    ByteArrayInputStream(ByteArray(0))
                }
            return boundedStream.use { stream ->
                readResponse(status, responseHeaders, stream)
            }
        } finally {
            connection.disconnect()
        }
    }
}

private class BoundedInputStream(
    input: InputStream,
    private val maxBytes: Int,
) : FilterInputStream(input) {
    private var totalRead = 0

    override fun read(): Int {
        val b = super.read()
        if (b == -1) return -1
        totalRead++
        if (totalRead > maxBytes) {
            throw McpProtocolException(RESPONSE_TOO_LARGE_MESSAGE)
        }
        return b
    }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int {
        if (len <= 0) return 0
        val remaining = maxBytes - totalRead
        val toRead = minOf(len, remaining + 1)
        val read = super.read(b, off, toRead)
        if (read == -1) return -1
        totalRead += read
        if (totalRead > maxBytes) {
            throw McpProtocolException(RESPONSE_TOO_LARGE_MESSAGE)
        }
        return read
    }
}

private fun readBoundedUtf8(
    stream: InputStream,
    maxBytes: Int,
): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(CHUNK_SIZE_BYTES)
    var total = 0
    while (true) {
        val remaining = maxBytes - total
        val toRead = minOf(buffer.size, remaining + 1)
        val read = stream.read(buffer, 0, toRead)
        if (read == -1) break
        total += read
        if (total > maxBytes) {
            throw McpProtocolException(RESPONSE_TOO_LARGE_MESSAGE)
        }
        output.write(buffer, 0, read)
    }
    return output.toString(Charsets.UTF_8.name())
}

private class LocalFileReadException(
    cause: IOException,
) : Exception(cause)

private class LocalFileWriteException(
    cause: IOException,
) : Exception(cause)

private class LocalFileInputStream(
    input: InputStream,
) : FilterInputStream(input) {
    override fun read(): Int =
        try {
            super.read()
        } catch (e: IOException) {
            throw LocalFileReadException(e)
        }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int =
        try {
            super.read(b, off, len)
        } catch (e: IOException) {
            throw LocalFileReadException(e)
        }
}

private class LocalFileOutputStream(
    output: OutputStream,
) : FilterOutputStream(output) {
    var bytesWritten: Long = 0L
        private set

    override fun write(b: Int) {
        try {
            out.write(b)
            bytesWritten++
        } catch (e: IOException) {
            throw LocalFileWriteException(e)
        }
    }

    override fun write(
        b: ByteArray,
        off: Int,
        len: Int,
    ) {
        try {
            out.write(b, off, len)
            bytesWritten += len
        } catch (e: IOException) {
            throw LocalFileWriteException(e)
        }
    }

    override fun flush() {
        try {
            out.flush()
        } catch (e: IOException) {
            throw LocalFileWriteException(e)
        }
    }

    override fun close() {
        try {
            out.close()
        } catch (e: IOException) {
            throw LocalFileWriteException(e)
        }
    }
}

/**
 * Minimal MCP client (Phase 3a, Route B — hand-rolled JSON-RPC over
 * Streamable HTTP). Stateless per call: a fresh `initialize` per
 * transcription, no connection held open — which also matches the
 * record-then-send rule (the mic is never streamed).
 *
 * [transcribeAudio], [speakText], [describeImage], [translateText]
 * and [summarizeText] never throw: transport and protocol failures come
 * back as outcome failures.
 */
class McpClient(
    private val transport: McpTransport,
    private val config: McpConfig,
) {
    suspend fun transcribeAudio(
        audioBytes: ByteArray,
        mimeType: String,
        language: String?,
    ): TranscribeOutcome {
        val (endpoint, headers) = prepareCall() ?: return TranscribeOutcome.Failure(McpFailure.NotConfigured)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return TranscribeOutcome.Failure(initFailure)
            callTranscribeStream(endpoint, headers) { out ->
                ByteArrayInputStream(audioBytes).use { input ->
                    writeTranscribeToolsCall(out, TOOLS_CALL_ID, input, mimeType, language)
                }
            }
        } catch (ignored: IOException) {
            TranscribeOutcome.Failure(McpFailure.Unreachable)
        } catch (e: McpProtocolException) {
            TranscribeOutcome.Failure(McpFailure.Protocol(e.message ?: UNREADABLE_REPLY_MESSAGE))
        } catch (ignored: OutOfMemoryError) {
            TranscribeOutcome.Failure(McpFailure.ToolError(OUT_OF_MEMORY_MESSAGE))
        }
    }

    /**
     * Stream [audioFile] from disk to the `transcribe_audio` tool without loading
     * the full recording into memory. Completes [initializeSession] before opening
     * the file so failed handshakes perform no media I/O.
     */
    suspend fun transcribeAudioFile(
        audioFile: File,
        mimeType: String,
        language: String?,
    ): TranscribeOutcome {
        val (endpoint, headers) = prepareCall() ?: return TranscribeOutcome.Failure(McpFailure.NotConfigured)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return TranscribeOutcome.Failure(initFailure)
            val fileInput =
                try {
                    FileInputStream(audioFile)
                } catch (ignored: IOException) {
                    return TranscribeOutcome.Failure(McpFailure.ToolError(UNREADABLE_RECORDING_MESSAGE))
                }
            LocalFileInputStream(fileInput).use { input ->
                callTranscribeStream(endpoint, headers) { out ->
                    writeTranscribeToolsCall(out, TOOLS_CALL_ID, input, mimeType, language)
                }
            }
        } catch (ignored: LocalFileReadException) {
            TranscribeOutcome.Failure(McpFailure.ToolError(UNREADABLE_RECORDING_MESSAGE))
        } catch (ignored: IOException) {
            TranscribeOutcome.Failure(McpFailure.Unreachable)
        } catch (e: McpProtocolException) {
            TranscribeOutcome.Failure(McpFailure.Protocol(e.message ?: UNREADABLE_REPLY_MESSAGE))
        } catch (ignored: OutOfMemoryError) {
            TranscribeOutcome.Failure(McpFailure.ToolError(OUT_OF_MEMORY_MESSAGE))
        }
    }

    /** Send [text] to the `speak_text` tool; the reply carries a WAV. */
    suspend fun speakText(
        text: String,
        voice: String? = null,
        language: String? = "en",
    ): TtsOutcome {
        val (endpoint, headers) = prepareCall() ?: return TtsOutcome.Failure(McpFailure.NotConfigured)
        val arguments = McpJsonRpc.buildSpeakArguments(text, voice, language)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return TtsOutcome.Failure(initFailure)
            callSpeak(endpoint, headers, arguments)
        } catch (ignored: IOException) {
            TtsOutcome.Failure(McpFailure.Unreachable)
        } catch (e: McpProtocolException) {
            TtsOutcome.Failure(McpFailure.Protocol(e.message ?: UNREADABLE_REPLY_MESSAGE))
        } catch (ignored: OutOfMemoryError) {
            TtsOutcome.Failure(McpFailure.ToolError(OUT_OF_MEMORY_MESSAGE))
        }
    }

    /**
     * Send [text] to the `speak_text` tool and stream the decoded WAV directly
     * into [outputFile] without buffering the full response or audio in memory.
     * Completes [initializeSession] before opening [outputFile], and deletes
     * partial output on any error or cancellation.
     */
    suspend fun speakTextToFile(
        text: String,
        outputFile: File,
        voice: String? = null,
        language: String? = "en",
    ): TtsFileOutcome {
        val (endpoint, headers) = prepareCall() ?: return TtsFileOutcome.Failure(McpFailure.NotConfigured)
        val arguments = McpJsonRpc.buildSpeakArguments(text, voice, language)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return TtsFileOutcome.Failure(initFailure)
            val fileOutput =
                try {
                    FileOutputStream(outputFile)
                } catch (ignored: IOException) {
                    return TtsFileOutcome.Failure(McpFailure.ToolError(UNWRITABLE_AUDIO_MESSAGE))
                }
            streamSpeakIntoFile(endpoint, headers, arguments, outputFile, fileOutput)
        } catch (ignored: LocalFileWriteException) {
            TtsFileOutcome.Failure(McpFailure.ToolError(UNWRITABLE_AUDIO_MESSAGE))
        } catch (ignored: IOException) {
            TtsFileOutcome.Failure(McpFailure.Unreachable)
        } catch (e: McpProtocolException) {
            TtsFileOutcome.Failure(McpFailure.Protocol(e.message ?: UNREADABLE_REPLY_MESSAGE))
        } catch (ignored: OutOfMemoryError) {
            TtsFileOutcome.Failure(McpFailure.ToolError(OUT_OF_MEMORY_MESSAGE))
        }
    }

    /** Send prepared [imageBytes] to the `describe_image` tool; the reply carries a description. */
    suspend fun describeImage(
        imageBytes: ByteArray,
        mimeType: String,
    ): VisionOutcome {
        val (endpoint, headers) = prepareCall() ?: return VisionOutcome.Failure(McpFailure.NotConfigured)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return VisionOutcome.Failure(initFailure)
            callDescribeStream(endpoint, headers) { out ->
                ByteArrayInputStream(imageBytes).use { input ->
                    writeDescribeToolsCall(out, TOOLS_CALL_ID, input, mimeType)
                }
            }
        } catch (ignored: IOException) {
            VisionOutcome.Failure(McpFailure.Unreachable)
        } catch (e: McpProtocolException) {
            VisionOutcome.Failure(McpFailure.Protocol(e.message ?: UNREADABLE_REPLY_MESSAGE))
        } catch (ignored: OutOfMemoryError) {
            VisionOutcome.Failure(McpFailure.ToolError(OUT_OF_MEMORY_MESSAGE))
        }
    }

    /** Send [text] to the `translate_text` tool; the reply carries an English translation. */
    suspend fun translateText(
        text: String,
        targetLanguage: String = "en",
    ): TranslationOutcome {
        val (endpoint, headers) = prepareCall() ?: return TranslationOutcome.Failure(McpFailure.NotConfigured)
        val arguments = buildTranslateArguments(text, targetLanguage)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return TranslationOutcome.Failure(initFailure)
            callTranslate(endpoint, headers, arguments)
        } catch (ignored: IOException) {
            TranslationOutcome.Failure(McpFailure.Unreachable)
        } catch (e: McpProtocolException) {
            TranslationOutcome.Failure(McpFailure.Protocol(e.message ?: UNREADABLE_REPLY_MESSAGE))
        } catch (ignored: OutOfMemoryError) {
            TranslationOutcome.Failure(McpFailure.ToolError(OUT_OF_MEMORY_MESSAGE))
        }
    }

    /** Send [text] to the `summarize_text` tool; the reply carries a short summary. */
    suspend fun summarizeText(text: String): SummarizeOutcome {
        val (endpoint, headers) = prepareCall() ?: return SummarizeOutcome.Failure(McpFailure.NotConfigured)
        val arguments = buildSummarizeArguments(text)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return SummarizeOutcome.Failure(initFailure)
            callSummarize(endpoint, headers, arguments)
        } catch (ignored: IOException) {
            SummarizeOutcome.Failure(McpFailure.Unreachable)
        } catch (e: McpProtocolException) {
            SummarizeOutcome.Failure(McpFailure.Protocol(e.message ?: UNREADABLE_REPLY_MESSAGE))
        } catch (ignored: OutOfMemoryError) {
            SummarizeOutcome.Failure(McpFailure.ToolError(OUT_OF_MEMORY_MESSAGE))
        }
    }

    /**
     * Endpoint + headers for one call, or null when the config is
     * unusable (disabled, or no usable server URL).
     */
    private fun prepareCall(): Pair<String, MutableMap<String, String>>? {
        if (!McpConfig.isConfigured(config)) return null
        val baseUrl = McpConfig.normalizeServerUrl(config.serverUrl) ?: return null
        val endpoint = if (baseUrl.endsWith("/mcp")) baseUrl else "$baseUrl/mcp"
        val headers =
            mutableMapOf(
                "Content-Type" to "application/json",
                "Accept" to "application/json, text/event-stream",
            )
        // Send the saved token only when it is usable as a
        // header value (see usableBearerToken): surrounding
        // whitespace from a paste is trimmed, an unusable
        // token is dropped rather than echoed.
        usableBearerToken(config.bearerToken)?.let { headers["Authorization"] = "Bearer $it" }
        return endpoint to headers
    }

    /**
     * The `initialize` handshake plus the `notifications/initialized`
     * fire-and-forget. Returns the failure, or null when the session is
     * ready. Captures the `Mcp-Session-Id` header into [headers] when
     * the server sends one.
     */
    private suspend fun initializeSession(
        endpoint: String,
        headers: MutableMap<String, String>,
    ): McpFailure? {
        val initResponse = transport.post(endpoint, headers, McpJsonRpc.buildInitialize(INITIALIZE_ID))
        if (initResponse.status !in HTTP_OK until HTTP_MULTIPLE_CHOICES) {
            return McpFailure.Protocol("Server doesn't speak MCP here — check the address")
        }
        val initParsed = parseResponseBody(initResponse.body, INITIALIZE_ID) ?: return unreadableBodyFailure(initResponse.body)
        if (initParsed is McpResponse.Error) {
            return McpFailure.Protocol("Server doesn't speak MCP here — check the address")
        }
        if (initParsed is McpResponse.Success && !isInitializeResult(initParsed.result)) {
            return McpFailure.Protocol("Server doesn't speak MCP here — check the address")
        }
        // Capture the session id only when it is usable as a
        // header value (see usableSessionId): it is
        // server-controlled and echoed on every later
        // request, so an unusable one is dropped rather than
        // echoed.
        initResponse.headers.entries
            .firstOrNull { it.key.equals(SESSION_HEADER, ignoreCase = true) && usableSessionId(it.value) }
            ?.let { headers[SESSION_HEADER] = it.value }
        // Name the negotiated protocol version on every
        // request after initialize (see
        // negotiatedProtocolVersion): newer Streamable HTTP
        // servers 400 the notification/tools-call without
        // the header, older ones ignore it.
        if (initParsed is McpResponse.Success) {
            headers[PROTOCOL_VERSION_HEADER] = negotiatedProtocolVersion(initParsed.result)
        }
        try {
            transport.post(endpoint, headers, McpJsonRpc.INITIALIZED_NOTIFICATION)
        } catch (ignored: IOException) {
            // A server that 400s a notification must not fail the transcription.
        } catch (ignored: McpProtocolException) {
            // Notification response body is ignored.
        }
        return null
    }

    /** The `tools/call` round-trip for one tool, before tool-specific parsing. */
    private suspend fun callTool(
        endpoint: String,
        headers: Map<String, String>,
        toolName: String,
        arguments: String,
    ): ToolCallOutcome {
        val callResponse =
            transport.post(
                endpoint,
                headers,
                McpJsonRpc.buildToolsCall(TOOLS_CALL_ID, toolName, arguments),
            )
        return handleToolCallResponse(toolName, callResponse)
    }

    /** Streaming `tools/call` round-trip for tools carrying large binary payloads. */
    private suspend fun callToolStream(
        endpoint: String,
        headers: Map<String, String>,
        toolName: String,
        writeBody: (OutputStream) -> Unit,
    ): ToolCallOutcome {
        val callResponse = transport.postStream(endpoint, headers, writeBody)
        return handleToolCallResponse(toolName, callResponse)
    }

    private fun handleToolCallResponse(
        toolName: String,
        callResponse: McpHttpResponse,
    ): ToolCallOutcome {
        if (callResponse.status !in HTTP_OK until HTTP_MULTIPLE_CHOICES) {
            return ToolCallOutcome.Failure(McpFailure.ServerError(callResponse.status))
        }
        val callParsed =
            parseResponseBody(callResponse.body, TOOLS_CALL_ID)
                ?: return ToolCallOutcome.Failure(unreadableBodyFailure(callResponse.body))
        return when (callParsed) {
            is McpResponse.Error -> {
                val text =
                    if (callParsed.code == METHOD_NOT_FOUND_CODE) {
                        "Server has no $toolName tool — is the right server running?"
                    } else {
                        callParsed.message
                    }
                ToolCallOutcome.Failure(McpFailure.ToolError(text))
            }
            is McpResponse.Success -> ToolCallOutcome.Success(callParsed.result)
        }
    }

    /** The `tools/call` round-trip for `transcribe_audio`, parsed to a transcript. */
    private suspend fun callTranscribeStream(
        endpoint: String,
        headers: Map<String, String>,
        writeBody: (OutputStream) -> Unit,
    ): TranscribeOutcome {
        return when (val outcome = callToolStream(endpoint, headers, McpJsonRpc.TOOL_TRANSCRIBE_AUDIO, writeBody)) {
            is ToolCallOutcome.Failure -> TranscribeOutcome.Failure(outcome.failure)
            is ToolCallOutcome.Success -> {
                val result =
                    try {
                        McpJsonRpc.parseToolsCallResult(outcome.result)
                    } catch (e: McpProtocolException) {
                        return TranscribeOutcome.Failure(McpFailure.Protocol(e.message ?: "Bad tool result from server"))
                    }
                if (result.isError) {
                    TranscribeOutcome.Failure(McpFailure.ToolError(result.errorText ?: result.transcript))
                } else {
                    TranscribeOutcome.Success(result)
                }
            }
        }
    }

    /** The `tools/call` round-trip for `speak_text`, streamed to memory via [ByteArrayOutputStream]. */
    private suspend fun callSpeak(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
    ): TtsOutcome {
        val audioOut = ByteArrayOutputStream()
        return when (val outcome = callSpeakToStream(endpoint, headers, arguments, audioOut)) {
            is StreamSpeakOutcome.Failure -> TtsOutcome.Failure(outcome.failure)
            is StreamSpeakOutcome.Success ->
                TtsOutcome.Success(
                    TtsResult(
                        audioBytes = audioOut.toByteArray(),
                        mimeType = outcome.mimeType,
                        durationSeconds = outcome.durationSeconds,
                        isError = false,
                        errorText = null,
                    ),
                )
        }
    }

    private suspend fun streamSpeakIntoFile(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
        outputFile: File,
        fileOutput: FileOutputStream,
    ): TtsFileOutcome {
        var succeeded = false
        try {
            val countingOut = LocalFileOutputStream(fileOutput)
            val outcome =
                countingOut.use { out ->
                    callSpeakToStream(endpoint, headers, arguments, out)
                }
            return when (outcome) {
                is StreamSpeakOutcome.Failure -> TtsFileOutcome.Failure(outcome.failure)
                is StreamSpeakOutcome.Success -> {
                    succeeded = true
                    TtsFileOutcome.Success(
                        TtsFileResult(
                            file = outputFile,
                            mimeType = outcome.mimeType,
                            durationSeconds = outcome.durationSeconds,
                            bytesWritten = countingOut.bytesWritten,
                        ),
                    )
                }
            }
        } finally {
            if (!succeeded) {
                outputFile.delete()
            }
        }
    }

    private suspend fun callSpeakToStream(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
        audioOut: OutputStream,
    ): StreamSpeakOutcome {
        val requestBody = McpJsonRpc.buildToolsCall(TOOLS_CALL_ID, McpJsonRpc.TOOL_SPEAK_TEXT, arguments)
        return transport.postForStream(endpoint, headers, requestBody) { status, _, bodyStream ->
            if (status !in HTTP_OK until HTTP_MULTIPLE_CHOICES) {
                StreamSpeakOutcome.Failure(McpFailure.ServerError(status))
            } else {
                mapSpeakStreamResponse(parseSpeakStreamResponse(bodyStream, audioOut, TOOLS_CALL_ID))
            }
        }
    }

    private fun mapSpeakStreamResponse(response: SpeakStreamResponse): StreamSpeakOutcome =
        when (response) {
            is SpeakStreamResponse.Audio -> StreamSpeakOutcome.Success(response.mimeType, response.durationSeconds)
            is SpeakStreamResponse.ToolError ->
                StreamSpeakOutcome.Failure(McpFailure.ToolError(response.errorText ?: "Speech server could not read that"))
            is SpeakStreamResponse.RpcError -> {
                val text =
                    if (response.code == METHOD_NOT_FOUND_CODE) {
                        "Server has no ${McpJsonRpc.TOOL_SPEAK_TEXT} tool — is the right server running?"
                    } else {
                        response.message
                    }
                StreamSpeakOutcome.Failure(McpFailure.ToolError(text))
            }
            is SpeakStreamResponse.ProtocolError -> StreamSpeakOutcome.Failure(McpFailure.Protocol(response.message))
            SpeakStreamResponse.EmptyReply -> StreamSpeakOutcome.Failure(McpFailure.Protocol(EMPTY_REPLY_MESSAGE))
            SpeakStreamResponse.UnreadableReply -> StreamSpeakOutcome.Failure(McpFailure.Protocol(UNREADABLE_REPLY_MESSAGE))
        }

    /** The `tools/call` round-trip for `describe_image`, parsed to a description. */
    private suspend fun callDescribeStream(
        endpoint: String,
        headers: Map<String, String>,
        writeBody: (OutputStream) -> Unit,
    ): VisionOutcome {
        return when (val outcome = callToolStream(endpoint, headers, McpJsonRpc.TOOL_DESCRIBE_IMAGE, writeBody)) {
            is ToolCallOutcome.Failure -> VisionOutcome.Failure(outcome.failure)
            is ToolCallOutcome.Success -> {
                val result =
                    try {
                        parseDescribeResult(outcome.result)
                    } catch (e: McpProtocolException) {
                        return VisionOutcome.Failure(McpFailure.Protocol(e.message ?: "Bad tool result from server"))
                    }
                if (result.isError) {
                    VisionOutcome.Failure(McpFailure.ToolError(result.errorText ?: "Image server could not describe that"))
                } else {
                    VisionOutcome.Success(result)
                }
            }
        }
    }

    /** The `tools/call` round-trip for `translate_text`, parsed to a translation. */
    private suspend fun callTranslate(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
    ): TranslationOutcome {
        return when (val outcome = callTool(endpoint, headers, McpJsonRpc.TOOL_TRANSLATE_TEXT, arguments)) {
            is ToolCallOutcome.Failure -> TranslationOutcome.Failure(outcome.failure)
            is ToolCallOutcome.Success -> {
                val result =
                    try {
                        parseTranslateResult(outcome.result)
                    } catch (e: McpProtocolException) {
                        return TranslationOutcome.Failure(McpFailure.Protocol(e.message ?: "Bad tool result from server"))
                    }
                if (result.isError) {
                    TranslationOutcome.Failure(McpFailure.ToolError(result.errorText ?: "Translation server could not translate that"))
                } else {
                    TranslationOutcome.Success(result)
                }
            }
        }
    }

    /** The `tools/call` round-trip for `summarize_text`, parsed to a summary. */
    private suspend fun callSummarize(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
    ): SummarizeOutcome {
        return when (val outcome = callTool(endpoint, headers, McpJsonRpc.TOOL_SUMMARIZE_TEXT, arguments)) {
            is ToolCallOutcome.Failure -> SummarizeOutcome.Failure(outcome.failure)
            is ToolCallOutcome.Success -> {
                val result =
                    try {
                        parseSummarizeResult(outcome.result)
                    } catch (e: McpProtocolException) {
                        return SummarizeOutcome.Failure(McpFailure.Protocol(e.message ?: "Bad tool result from server"))
                    }
                if (result.isError) {
                    SummarizeOutcome.Failure(McpFailure.ToolError(result.errorText ?: "Summary server could not summarise that"))
                } else {
                    SummarizeOutcome.Success(result)
                }
            }
        }
    }

    private fun unreadableBodyFailure(body: String): McpFailure = McpFailure.Protocol(if (body.isBlank()) EMPTY_REPLY_MESSAGE else UNREADABLE_REPLY_MESSAGE)
}

const val MCP_CHUNK_SIZE_BYTES = 16 * 1024
const val MCP_MAX_RESPONSE_BYTES = 4 * 1024 * 1024

private const val CHUNK_SIZE_BYTES = MCP_CHUNK_SIZE_BYTES
private const val MAX_RESPONSE_BYTES = MCP_MAX_RESPONSE_BYTES
private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 60_000
private const val INITIALIZE_ID = 1
private const val TOOLS_CALL_ID = 2
private const val METHOD_NOT_FOUND_CODE = -32601
private const val SESSION_HEADER = "Mcp-Session-Id"
private const val PROTOCOL_VERSION_HEADER = "MCP-Protocol-Version"
private const val MAX_PROTOCOL_VERSION_CHARS = 32
private const val MAX_SESSION_ID_CHARS = 512
private const val MAX_BEARER_TOKEN_CHARS = 8192
private const val HTTP_OK = HttpURLConnection.HTTP_OK
private const val HTTP_MULTIPLE_CHOICES = HttpURLConnection.HTTP_MULT_CHOICE
private const val EMPTY_REPLY_MESSAGE = "Server sent an empty reply"
private const val UNREADABLE_REPLY_MESSAGE = "Server sent a reply the client could not read"
private const val RESPONSE_TOO_LARGE_MESSAGE = "Server reply was too large to read"
private const val UNREADABLE_RECORDING_MESSAGE = "Could not read the recording"
private const val UNWRITABLE_AUDIO_MESSAGE = "Unable to play speech"
private const val OUT_OF_MEMORY_MESSAGE = "Not enough memory to finish this request"

/**
 * The protocol version to name in the `MCP-Protocol-Version`
 * header after initialize. Streamable HTTP servers from the
 * 2025-06-18 revision on require that header, carrying the
 * negotiated version, on every request after initialize and
 * answer 400 without it, so a clean handshake still failed
 * at the notification/tools-call step. The negotiated value
 * is server-controlled, so only a short version-shaped
 * string (letters, digits, `-`, `_`, `.`) is carried into a
 * header; a missing, empty, overlong, or header-breaking
 * value falls back to the pinned version this client
 * offered in initialize.
 */
private fun negotiatedProtocolVersion(result: JsonValue): String {
    val version =
        ((result as? JsonValue.JsonObject)?.entries?.get("protocolVersion") as? JsonValue.JsonString)?.value
    if (version.isNullOrEmpty() || version.length > MAX_PROTOCOL_VERSION_CHARS) {
        return McpJsonRpc.PROTOCOL_VERSION
    }
    val versionShaped =
        version.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' || it == '-' || it == '_' || it == '.' }
    return if (versionShaped) version else McpJsonRpc.PROTOCOL_VERSION
}

/**
 * Whether a server-sent `Mcp-Session-Id` may be echoed in a
 * header on later requests. The MCP spec restricts session
 * ids to visible ASCII (0x21-0x7E); echoing anything else
 * (blank, spaces, controls, non-ASCII) makes the platform
 * header writer throw out of a call that promises never to
 * throw, and an unbounded value bloats every request. An
 * unusable id is dropped and the call goes ahead without
 * it, the same way a stateless server's missing header is
 * handled.
 */
private fun usableSessionId(value: String): Boolean = value.isNotEmpty() && value.length <= MAX_SESSION_ID_CHARS && value.all { it.code in 0x21..0x7E }

/**
 * The saved bearer token as it may be sent in the
 * `Authorization` header, or null when it may not be sent
 * at all. A pasted token often carries surrounding
 * whitespace, so that is trimmed first. What remains must
 * be non-empty, bounded, and visible ASCII only
 * (0x21-0x7E, the shape real tokens take): internal
 * spaces, controls, or non-ASCII would make the platform
 * header writer throw out of a call that promises never
 * to throw, a CRLF would inject extra header lines, and
 * an unbounded value bloats every request. An unusable
 * token is dropped and the call goes ahead without it,
 * so the server's own auth answer surfaces instead of a
 * crash.
 */
private fun usableBearerToken(raw: String): String? {
    val token = raw.trim()
    val usable =
        token.isNotEmpty() &&
            token.length <= MAX_BEARER_TOKEN_CHARS &&
            token.all { it.code in 0x21..0x7E }
    return if (usable) token else null
}
