package com.teleflip.app.mcp

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Failures a transcription attempt can end in. Every one maps to a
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
 * [transcribeAudio] never throws: transport and protocol failures come
 * back as [TranscribeOutcome.Failure].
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
        if (!McpConfig.isConfigured(config)) return TranscribeOutcome.Failure(McpFailure.NotConfigured)
        val baseUrl =
            McpConfig.normalizeServerUrl(config.serverUrl)
                ?: return TranscribeOutcome.Failure(McpFailure.NotConfigured)
        val endpoint = if (baseUrl.endsWith("/mcp")) baseUrl else "$baseUrl/mcp"
        val audioBase64 = Base64.getEncoder().encodeToString(audioBytes)
        val arguments = McpJsonRpc.buildTranscribeArguments(audioBase64, mimeType, language)
        val headers =
            mutableMapOf(
                "Content-Type" to "application/json",
                "Accept" to "application/json, text/event-stream",
            )
        if (config.bearerToken.isNotBlank()) headers["Authorization"] = "Bearer ${config.bearerToken}"

        return try {
            val initFailure = initializeSession(endpoint, headers)
            if (initFailure != null) return TranscribeOutcome.Failure(initFailure)
            callTranscribe(endpoint, headers, arguments)
        } catch (ignored: IOException) {
            TranscribeOutcome.Failure(McpFailure.Unreachable)
        }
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

    /** The `tools/call` round-trip for `transcribe_audio`. */
    private suspend fun callTranscribe(
        endpoint: String,
        headers: Map<String, String>,
        arguments: String,
    ): TranscribeOutcome {
        val callResponse =
            transport.post(
                endpoint,
                headers,
                McpJsonRpc.buildToolsCall(TOOLS_CALL_ID, McpJsonRpc.TOOL_TRANSCRIBE_AUDIO, arguments),
            )
        if (callResponse.status !in HTTP_OK until HTTP_MULTIPLE_CHOICES) {
            return TranscribeOutcome.Failure(McpFailure.ServerError(callResponse.status))
        }
        val callParsed = parseBody(callResponse.body) ?: return protocolFailure(callResponse.body)
        return when (callParsed) {
            is McpResponse.Error -> {
                val text =
                    if (callParsed.code == METHOD_NOT_FOUND_CODE) {
                        "Server has no transcribe_audio tool — is the right server running?"
                    } else {
                        callParsed.message
                    }
                TranscribeOutcome.Failure(McpFailure.ToolError(text))
            }
            is McpResponse.Success -> {
                val result =
                    try {
                        McpJsonRpc.parseToolsCallResult(callParsed.result)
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

    private fun protocolFailure(body: String): TranscribeOutcome = TranscribeOutcome.Failure(unreadableBodyFailure(body))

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
