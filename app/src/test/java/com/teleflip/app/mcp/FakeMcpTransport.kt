package com.teleflip.app.mcp

/** Test-only transport: records every POST and answers from [handler]. */
class FakeMcpTransport(
    private val handler: (request: RecordedRequest) -> McpHttpResponse,
) : McpTransport {
    data class RecordedRequest(
        val url: String,
        val headers: Map<String, String>,
        val body: String,
    )

    val requests = mutableListOf<RecordedRequest>()

    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): McpHttpResponse {
        // Snapshot the headers: the client mutates its map between posts
        // (session id), and the record must show what each post carried.
        val request = RecordedRequest(url, headers.toMap(), body)
        requests.add(request)
        return handler(request)
    }
}

/** Canned `initialize` success, carrying a session id header. */
fun initializeResponse(): McpHttpResponse =
    McpHttpResponse(
        status = 200,
        headers = mapOf("Mcp-Session-Id" to "sess-1"),
        body = """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26","serverInfo":{"name":"test","version":"0"}}}""",
    )

/** Canned `tools/call` success returning [transcript] as JSON text. */
fun transcribeSuccessResponse(transcript: String = "hello world"): McpHttpResponse {
    val text = McpJsonRpc.jsonEscape("""{"transcript":"$transcript","language":"en"}""")
    return McpHttpResponse(
        status = 200,
        headers = emptyMap(),
        body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$text"}]}}""",
    )
}

/** Canned `tools/call` success returning [audioBytes] as base64 WAV JSON text. */
fun speakSuccessResponse(
    audioBytes: ByteArray = byteArrayOf(0x52, 0x49, 0x46, 0x46),
    durationSeconds: Double = 1.5,
): McpHttpResponse {
    val audioBase64 =
        java.util.Base64
            .getEncoder()
            .encodeToString(audioBytes)
    val text = McpJsonRpc.jsonEscape("""{"audio_base64":"$audioBase64","mime_type":"audio/wav","duration_seconds":$durationSeconds}""")
    return McpHttpResponse(
        status = 200,
        headers = emptyMap(),
        body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$text"}]}}""",
    )
}

/** Canned `tools/call` success returning [description] as JSON text. */
fun describeSuccessResponse(description: String = "a red house under a yellow sun"): McpHttpResponse {
    val text = McpJsonRpc.jsonEscape("""{"description":"$description"}""")
    return McpHttpResponse(
        status = 200,
        headers = emptyMap(),
        body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$text"}]}}""",
    )
}

/** Canned `tools/call` success returning [translation] as JSON text, with [sourceLanguage] when given. */
fun translateSuccessResponse(
    translation: String = "Hello, how are you?",
    sourceLanguage: String? = "es",
): McpHttpResponse {
    val languagePart = if (sourceLanguage == null) "" else ""","source_language":"$sourceLanguage""""
    val text = McpJsonRpc.jsonEscape("""{"translation":"$translation"$languagePart}""")
    return McpHttpResponse(
        status = 200,
        headers = emptyMap(),
        body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$text"}]}}""",
    )
}

/** Canned `tools/call` success returning [summary] as JSON text. */
fun summarizeSuccessResponse(summary: String = "TeleFlip is a keypad Telegram client."): McpHttpResponse {
    val text = McpJsonRpc.jsonEscape("""{"summary":"$summary"}""")
    return McpHttpResponse(
        status = 200,
        headers = emptyMap(),
        body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$text"}]}}""",
    )
}

/** A transport that answers the three-POST flow with a transcript. */
fun successTransport(transcript: String = "hello world"): FakeMcpTransport =
    FakeMcpTransport { request ->
        when {
            request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
            request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
            else -> transcribeSuccessResponse(transcript)
        }
    }
