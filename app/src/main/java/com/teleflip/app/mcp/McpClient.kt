package com.teleflip.app.mcp

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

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
}

/** The real transport: `HttpURLConnection`, stdlib only, no new deps. */
class HttpUrlConnectionTransport : McpTransport {
    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): McpHttpResponse {
        val connection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                doInput = true
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
            }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in HTTP_OK until HTTP_MULTIPLE_CHOICES) connection.inputStream else connection.errorStream
            val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val responseHeaders =
                connection.headerFields
                    .filterKeys { it != null }
                    .mapValues { it.value.firstOrNull().orEmpty() }
            return McpHttpResponse(status, responseHeaders, responseBody)
        } finally {
            connection.disconnect()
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
        val audioBase64 = Base64.getEncoder().encodeToString(audioBytes)
        val arguments = McpJsonRpc.buildTranscribeArguments(audioBase64, mimeType, language)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return TranscribeOutcome.Failure(initFailure)
            callTranscribe(endpoint, headers, arguments)
        } catch (ignored: IOException) {
            TranscribeOutcome.Failure(McpFailure.Unreachable)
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
        }
    }

    /** Send prepared [imageBytes] to the `describe_image` tool; the reply carries a description. */
    suspend fun describeImage(
        imageBytes: ByteArray,
        mimeType: String,
    ): VisionOutcome {
        val (endpoint, headers) = prepareCall() ?: return VisionOutcome.Failure(McpFailure.NotConfigured)
        val imageBase64 = Base64.getEncoder().encodeToString(imageBytes)
        val arguments = buildDescribeArguments(imageBase64, mimeType)

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return VisionOutcome.Failure(initFailure)
            callDescribe(endpoint, headers, arguments)
        } catch (ignored: IOException) {
            VisionOutcome.Failure(McpFailure.Unreachable)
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
        if (config.bearerToken.isNotBlank()) headers["Authorization"] = "Bearer ${config.bearerToken}"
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
        val initParsed = parseBody(initResponse.body) ?: return unreadableBodyFailure(initResponse.body)
        if (initParsed is McpResponse.Error) {
            return McpFailure.Protocol("Server doesn't speak MCP here — check the address")
        }
        initResponse.headers.entries
            .firstOrNull { it.key.equals(SESSION_HEADER, ignoreCase = true) }
            ?.value
            ?.let { headers[SESSION_HEADER] = it }
        try {
            transport.post(endpoint, headers, McpJsonRpc.buildInitializedNotification())
        } catch (ignored: IOException) {
            // A server that 400s a notification must not fail the transcription.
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
        if (callResponse.status !in HTTP_OK until HTTP_MULTIPLE_CHOICES) {
            return ToolCallOutcome.Failure(McpFailure.ServerError(callResponse.status))
        }
        val callParsed = parseBody(callResponse.body) ?: return ToolCallOutcome.Failure(unreadableBodyFailure(callResponse.body))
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
    private suspend fun callTranscribe(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
    ): TranscribeOutcome {
        return when (val outcome = callTool(endpoint, headers, McpJsonRpc.TOOL_TRANSCRIBE_AUDIO, arguments)) {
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

    /** The `tools/call` round-trip for `speak_text`, parsed to audio bytes. */
    private suspend fun callSpeak(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
    ): TtsOutcome {
        return when (val outcome = callTool(endpoint, headers, McpJsonRpc.TOOL_SPEAK_TEXT, arguments)) {
            is ToolCallOutcome.Failure -> TtsOutcome.Failure(outcome.failure)
            is ToolCallOutcome.Success -> {
                val result =
                    try {
                        McpJsonRpc.parseSpeakResult(outcome.result)
                    } catch (e: McpProtocolException) {
                        return TtsOutcome.Failure(McpFailure.Protocol(e.message ?: "Bad tool result from server"))
                    }
                if (result.isError) {
                    TtsOutcome.Failure(McpFailure.ToolError(result.errorText ?: "Speech server could not read that"))
                } else {
                    TtsOutcome.Success(result)
                }
            }
        }
    }

    /** The `tools/call` round-trip for `describe_image`, parsed to a description. */
    private suspend fun callDescribe(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
    ): VisionOutcome {
        return when (val outcome = callTool(endpoint, headers, McpJsonRpc.TOOL_DESCRIBE_IMAGE, arguments)) {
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

    /**
     * Parse a response body: plain JSON first, SSE `data:` lines second.
     * Returns null when nothing in the body parses as JSON-RPC.
     */
    private fun parseBody(body: String): McpResponse? {
        val candidates = McpJsonRpc.extractSseData(body)
        for (candidate in candidates) {
            try {
                return McpJsonRpc.parseResponse(candidate)
            } catch (ignored: McpProtocolException) {
                continue
            }
        }
        return null
    }

    private fun unreadableBodyFailure(body: String): McpFailure = McpFailure.Protocol(if (body.isBlank()) EMPTY_REPLY_MESSAGE else UNREADABLE_REPLY_MESSAGE)
}

private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 60_000
private const val INITIALIZE_ID = 1
private const val TOOLS_CALL_ID = 2
private const val METHOD_NOT_FOUND_CODE = -32601
private const val SESSION_HEADER = "Mcp-Session-Id"
private const val HTTP_OK = HttpURLConnection.HTTP_OK
private const val HTTP_MULTIPLE_CHOICES = HttpURLConnection.HTTP_MULT_CHOICE
private const val EMPTY_REPLY_MESSAGE = "Server sent an empty reply"
private const val UNREADABLE_REPLY_MESSAGE = "Server sent a reply the client could not read"
