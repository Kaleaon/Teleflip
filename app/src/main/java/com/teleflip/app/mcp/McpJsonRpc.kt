package com.teleflip.app.mcp

import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

/*
 * Minimal JSON-RPC 2.0 layer for the MCP client (Phase 3a, Route B).
 *
 * Hand-rolled on purpose: the app has no JSON library on the unit-test
 * classpath (`org.json` lives in `android.jar`, whose methods throw in
 * plain-JUnit tests), and Route B is defined as zero new dependencies.
 * The shapes here are exactly the three requests the client sends plus
 * the two responses it reads — this is not a general JSON library.
 *
 * Protocol version `2025-03-26` is pinned from the plan; re-confirm it
 * against the live MCP docs when a real server is first connected
 * (Phase 3b). The client also accepts a plain-JSON response body or an
 * SSE stream, so servers that answer either way both work.
 */

/** Transcript returned by the `transcribe_audio` tool. */
data class SttResult(
    val transcript: String,
    val language: String?,
    val isError: Boolean,
    val errorText: String?,
)

/**
 * Audio returned by the `speak_text` tool (Phase 5a). A plain class, not
 * a data class: a `ByteArray` property breaks data-class equality.
 */
class TtsResult(
    val audioBytes: ByteArray,
    val mimeType: String?,
    val durationSeconds: Double?,
    val isError: Boolean,
    val errorText: String?,
)

/** A parsed JSON-RPC 2.0 response. */
sealed interface McpResponse {
    data class Success(
        val id: JsonValue,
        val result: JsonValue,
    ) : McpResponse

    data class Error(
        val id: JsonValue,
        val code: Int,
        val message: String,
    ) : McpResponse
}

/**
 * Outcome of streaming a `speak_text` JSON-RPC response (plain JSON or SSE)
 * directly into an [OutputStream] without buffering the full reply or decoded
 * audio in memory.
 */
sealed interface SpeakStreamResponse {
    data class Audio(
        val mimeType: String?,
        val durationSeconds: Double?,
    ) : SpeakStreamResponse

    data class ToolError(
        val errorText: String?,
    ) : SpeakStreamResponse

    data class RpcError(
        val code: Int,
        val message: String,
    ) : SpeakStreamResponse

    data class ProtocolError(
        val message: String,
    ) : SpeakStreamResponse

    data object EmptyReply : SpeakStreamResponse

    data object UnreadableReply : SpeakStreamResponse
}

/** Thrown when a server reply is not usable JSON-RPC. Never shown raw. */
class McpProtocolException(
    message: String,
) : Exception(message)

/** The smallest JSON value model this layer needs. */
sealed interface JsonValue {
    data class JsonObject(
        val entries: Map<String, JsonValue>,
    ) : JsonValue

    data class JsonArray(
        val items: List<JsonValue>,
    ) : JsonValue

    data class JsonString(
        val value: String,
    ) : JsonValue

    data class JsonNumber(
        val raw: String,
    ) : JsonValue

    data class JsonBoolean(
        val value: Boolean,
    ) : JsonValue

    data object JsonNull : JsonValue
}

object McpJsonRpc {
    const val PROTOCOL_VERSION = "2025-03-26"
    const val CLIENT_NAME = "Teleflip"
    const val CLIENT_VERSION = "1.0.0"
    const val TOOL_TRANSCRIBE_AUDIO = "transcribe_audio"
    const val TOOL_SPEAK_TEXT = "speak_text"
    const val TOOL_DESCRIBE_IMAGE = "describe_image"
    const val TOOL_TRANSLATE_TEXT = "translate_text"
    const val TOOL_SUMMARIZE_TEXT = "summarize_text"

    fun buildInitialize(id: Int): String =
        """{"jsonrpc":"2.0","id":$id,"method":"initialize","params":""" +
            """{"protocolVersion":"$PROTOCOL_VERSION","capabilities":{},""" +
            """"clientInfo":{"name":"$CLIENT_NAME","version":"$CLIENT_VERSION"}}}"""

    const val INITIALIZED_NOTIFICATION = """{"jsonrpc":"2.0","method":"notifications/initialized"}"""

    fun buildToolsCall(
        id: Int,
        name: String,
        argumentsJson: String,
    ): String =
        """{"jsonrpc":"2.0","id":$id,"method":"tools/call","params":""" +
            """{"name":${jsonString(name)},"arguments":$argumentsJson}}"""

    /** Arguments object for `transcribe_audio` (see the tool contract). */
    fun buildTranscribeArguments(
        audioBase64: String,
        mimeType: String,
        language: String?,
    ): String {
        val languagePart = if (language.isNullOrBlank()) "" else ""","language":${jsonString(language)}"""
        return """{"audio_base64":${jsonString(audioBase64)},"mime_type":${jsonString(mimeType)}$languagePart}"""
    }

    /** Arguments object for `speak_text` (see the tool contract). */
    fun buildSpeakArguments(
        text: String,
        voice: String?,
        language: String?,
    ): String {
        val voicePart = if (voice.isNullOrBlank()) "" else ""","voice":${jsonString(voice)}"""
        val languagePart = if (language.isNullOrBlank()) "" else ""","language":${jsonString(language)}"""
        return """{"text":${jsonString(text)}$voicePart$languagePart}"""
    }

    fun jsonEscape(value: String): String {
        val out = StringBuilder(value.length + 2)
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        out.append("\\u%04x".format(ch.code))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        return out.toString()
    }

    /**
     * Parse one JSON-RPC response object. Fails closed (throws
     * [McpProtocolException]) on a present `jsonrpc` member that is not
     * exactly `"2.0"`, a missing id, an id that is neither a string
     * nor a number, a string id past the server-side 128-char cap,
     * or a numeric id that is not a whole number in Int range
     * (this client only sends Int ids)
     * (JSON-RPC 2.0 section 5; a boolean/object/array id
     * cannot be the id this client sent, mirroring the server-side
     * request guard, slice 707), a request-shaped reply carrying a
     * `method` or `params` member (a request or notification is not
     * a response, however result-shaped the rest looks; mirroring the
     * server-side unknown-member guard, slice 722), any other
     * unknown top-level member (only jsonrpc/id/result/error belong
     * in a response; a typo'd "reslt" alongside a result, or a
     * stray relay field, is not this protocol), a reply that is
     * neither a result nor an error, a reply carrying both (JSON-RPC
     * 2.0 section 5 forbids it; the error must not silently win over
     * a result), or a
     * result that is not an object. A missing `jsonrpc` member is
     * tolerated, mirroring the server-side request guard (slice 712):
     * plain-JSON servers that omit it still work, but one that names a
     * different version is not speaking this protocol.
     */
    fun parseResponse(json: String): McpResponse {
        // A leading UTF-8 BOM is transport framing a server
        // or proxy may add, not part of the reply: it made a
        // well-formed reply fail as malformed JSON. Strip one
        // BOM (after any leading whitespace); a BOM anywhere
        // else stays malformed.
        val parsed = JsonParser(json.trimStart().removePrefix("\uFEFF")).parse()
        val obj = parsed as? JsonValue.JsonObject ?: throw McpProtocolException("Server reply is not an object")
        val version = obj.entries["jsonrpc"]
        if (version != null && (version as? JsonValue.JsonString)?.value != "2.0") {
            throw McpProtocolException("Server reply is not JSON-RPC 2.0")
        }
        val id = requireResponseId(obj)
        requireResponseMembers(obj)
        if (obj.entries.containsKey("result") && obj.entries.containsKey("error")) {
            throw McpProtocolException("Server reply has both result and error")
        }
        val error = obj.entries["error"]
        if (error != null) {
            val errorObj = error as? JsonValue.JsonObject ?: throw McpProtocolException("Server error is not an object")
            // Only code/message/data belong in an error object
            // (JSON-RPC 2.0 section 5.1), mirroring the unknown
            // top-level member guard: a typo'd "mesage" beside a
            // valid message, or a stray relay field, is not this
            // protocol. The data member stays tolerated.
            if (errorObj.entries.keys.any { it !in ERROR_MEMBERS }) {
                throw McpProtocolException("Server error has an unknown member")
            }
            val code =
                (errorObj.entries["code"] as? JsonValue.JsonNumber)?.raw?.toIntOrNull()
                    ?: throw McpProtocolException("Server error has no code")
            val message =
                (errorObj.entries["message"] as? JsonValue.JsonString)?.value
                    ?: throw McpProtocolException("Server error has no message")
            return McpResponse.Error(id, code, boundedErrorDisplay(message, MAX_RPC_ERROR_MESSAGE_CHARS))
        }
        val result = obj.entries["result"] ?: throw McpProtocolException("Server reply has neither result nor error")
        if (result !is JsonValue.JsonObject) throw McpProtocolException("Server result is not an object")
        return McpResponse.Success(id, result)
    }

    private fun requireResponseId(obj: JsonValue.JsonObject): JsonValue {
        val id = obj.entries["id"] ?: throw McpProtocolException("Server reply has no id")
        if (id is JsonValue.JsonNull) throw McpProtocolException("Server reply has no id")
        if (id !is JsonValue.JsonString && id !is JsonValue.JsonNumber) {
            throw McpProtocolException("Server reply id is not a string or number")
        }
        // Bounded like the server-side request id guard (slice 707):
        // this client only sends small integer ids, so a string id
        // past the cap cannot be an echo of one.
        if (id is JsonValue.JsonString && id.value.length > MAX_RESPONSE_ID_CHARS) {
            throw McpProtocolException("Server reply id is too long")
        }
        // This client only sends Int ids, and JSON-RPC 2.0
        // section 5 says ids SHOULD NOT contain fractional
        // parts: a fractional, exponent-form, non-finite, or
        // out-of-Int-range numeric id cannot be an echo of one.
        if (id is JsonValue.JsonNumber && id.raw.toIntOrNull() == null) {
            throw McpProtocolException("Server reply id is not a whole number")
        }
        return id
    }

    /**
     * Pull the `data:` payloads out of an SSE body. `[DONE]` lines are
     * skipped, and each run of consecutive `data:` lines also yields
     * its newline-joined payload last (multi-line SSE events). A
     * plain-JSON body is returned as a single item, so callers
     * can try JSON first and SSE second without branching.
     */
    fun extractSseData(body: String): List<String> {
        // Strip one leading UTF-8 BOM, as in parseResponse:
        // ahead of a plain-JSON body it hid the object, and
        // ahead of an SSE stream it hid the first data line.
        val trimmed = body.trim().removePrefix("\uFEFF").trim()
        if (trimmed.startsWith("{")) return listOf(trimmed)
        val items = mutableListOf<String>()
        val joined = mutableListOf<String>()
        var run = mutableListOf<String>()
        // SSE joins an event's data: lines with newlines, so
        // a server that pretty-prints its JSON (or splits a
        // long frame) sends one reply across several data:
        // lines and no single line parses. Each maximal run
        // of data: lines therefore also yields its joined
        // payload -- after every individual payload, so
        // sloppy servers that send whole frames on
        // consecutive data: lines with no blank line between
        // still read frame by frame and the join is only a
        // fallback. A blank line ends the event; [DONE]
        // ends it too and is never part of the reply; an
        // empty data: line contributes its newline.

        fun flushRun() {
            if (run.size > 1) joined.add(run.joinToString("\n"))
            run = mutableListOf()
        }
        for (rawLine in trimmed.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                flushRun()
                continue
            }
            if (!line.startsWith("data:")) continue
            val payload = line.removePrefix("data:").trim()
            if (payload == "[DONE]") {
                flushRun()
                continue
            }
            run.add(payload)
            if (payload.isNotEmpty()) items.add(payload)
        }
        flushRun()
        return items + joined
    }

    /**
     * Read a `tools/call` result: one `text` content block whose text is
     * either `{"transcript", "language"}` JSON or a bare transcript
     * (a server returning a bare transcript still works).
     */
    fun parseToolsCallResult(result: JsonValue): SttResult {
        val obj = result as? JsonValue.JsonObject ?: throw McpProtocolException("Tool result is not an object")
        val isError = toolResultIsError(obj)
        val text = extractToolText(obj)
        if (isError) return SttResult(transcript = "", language = null, isError = true, errorText = boundedToolErrorText(text))
        return parseTranscriptText(text)
    }

    /**
     * Read a `tools/call` result for `speak_text`: one `text` content
     * block whose text is `{"audio_base64", "mime_type",
     * "duration_seconds"}` JSON.
     */
    fun parseSpeakResult(result: JsonValue): TtsResult {
        val obj = result as? JsonValue.JsonObject ?: throw McpProtocolException("Tool result is not an object")
        val isError = toolResultIsError(obj)
        val text = extractToolText(obj)
        if (isError) {
            return TtsResult(
                audioBytes = byteArrayOf(),
                mimeType = null,
                durationSeconds = null,
                isError = true,
                errorText = boundedToolErrorText(text),
            )
        }
        return parseSpeakText(text)
    }
}

/**
 * Parse a response body (plain JSON or SSE `data:` frames),
 * returning the first frame that answers [expectedId], or
 * null when none does. A frame carrying any other id is
 * not this request's reply (JSON-RPC 2.0 section 5: the
 * response id must match the request id), yet the first
 * parseable frame used to win unchecked, so a server
 * frame answering some other request (or a string id this
 * client never sent) read as the initialize/tools-call
 * reply. Such frames are skipped like notifications, so a
 * later frame answering this request still lands.
 */
fun parseResponseBody(
    body: String,
    expectedId: Int,
): McpResponse? {
    for (candidate in McpJsonRpc.extractSseData(body)) {
        val parsed =
            try {
                McpJsonRpc.parseResponse(candidate)
            } catch (ignored: McpProtocolException) {
                continue
            }
        val id =
            when (parsed) {
                is McpResponse.Success -> parsed.id
                is McpResponse.Error -> parsed.id
            }
        if ((id as? JsonValue.JsonNumber)?.raw?.toIntOrNull() == expectedId) return parsed
    }
    return null
}

/**
 * Whether an `initialize` success result is shaped like an
 * MCP initialize result. The handshake previously accepted
 * any success object, so a numeric/null protocolVersion or
 * a non-object capabilities/serverInfo (or a non-string
 * serverInfo name/version) opened the session anyway and
 * only failed later, opaquely, on the first real call --
 * mirroring the server-side initialize-params guard. A
 * present protocolVersion must be a string (any string:
 * version negotiation answers with the server's supported
 * version, per MCP), capabilities/serverInfo when present
 * must be objects, and serverInfo's name/version when
 * present must be strings. Capabilities' inner members
 * get the same treatment the server side gives client
 * capabilities: a known server capability (experimental,
 * logging, completions, prompts, resources, tools) when
 * present must be an object, and its listChanged (prompts,
 * resources, tools) / subscribe (resources) when present
 * must be a boolean. serverInfo's remaining Implementation
 * members get the same treatment: title/websiteUrl when
 * present must be strings, and icons when present must be
 * an array of icon objects whose src/mimeType when present
 * are strings, sizes when present is an array of strings,
 * and theme when present is "light" or "dark"; the
 * top-level instructions when present must be a string.
 * Missing members and unknown members stay tolerated for
 * plain-JSON servers, matching the missing-"jsonrpc"
 * tolerance in [McpJsonRpc.parseResponse].
 */
fun isInitializeResult(result: JsonValue): Boolean {
    val obj = result as? JsonValue.JsonObject ?: return false
    val version = obj.entries["protocolVersion"]
    if (version != null && version !is JsonValue.JsonString) return false
    val instructions = obj.entries["instructions"]
    if (instructions != null && instructions !is JsonValue.JsonString) return false
    val capabilities = obj.entries["capabilities"]
    if (capabilities != null && capabilities !is JsonValue.JsonObject) return false
    if (capabilities is JsonValue.JsonObject && !isServerCapabilities(capabilities)) return false
    val serverInfo = obj.entries["serverInfo"] ?: return true
    if (serverInfo !is JsonValue.JsonObject) return false
    return isServerInfo(serverInfo)
}

private fun isServerInfo(serverInfo: JsonValue.JsonObject): Boolean {
    for (member in listOf("name", "version", "title", "websiteUrl")) {
        val value = serverInfo.entries[member]
        if (value != null && value !is JsonValue.JsonString) return false
    }
    val icons = serverInfo.entries["icons"] ?: return true
    if (icons !is JsonValue.JsonArray) return false
    return icons.items.all { it is JsonValue.JsonObject && isServerIcon(it) }
}

private fun isServerIcon(icon: JsonValue.JsonObject): Boolean {
    for (member in listOf("src", "mimeType")) {
        val value = icon.entries[member]
        if (value != null && value !is JsonValue.JsonString) return false
    }
    val sizes = icon.entries["sizes"]
    if (sizes != null && (sizes !is JsonValue.JsonArray || sizes.items.any { it !is JsonValue.JsonString })) {
        return false
    }
    val theme = icon.entries["theme"] ?: return true
    return theme is JsonValue.JsonString && (theme.value == "light" || theme.value == "dark")
}

private val SERVER_CAPABILITY_MEMBERS =
    setOf("experimental", "logging", "completions", "prompts", "resources", "tools")

private val LIST_CHANGED_CAPABILITIES = setOf("prompts", "resources", "tools")

private fun isServerCapabilities(capabilities: JsonValue.JsonObject): Boolean {
    for ((name, value) in capabilities.entries) {
        if (name !in SERVER_CAPABILITY_MEMBERS) continue
        val capability = value as? JsonValue.JsonObject ?: return false
        if (name in LIST_CHANGED_CAPABILITIES) {
            val listChanged = capability.entries["listChanged"]
            if (listChanged != null && listChanged !is JsonValue.JsonBoolean) return false
        }
        if (name == "resources") {
            val subscribe = capability.entries["subscribe"]
            if (subscribe != null && subscribe !is JsonValue.JsonBoolean) return false
        }
    }
    return true
}

/**
 * Arguments object for `describe_image` (see the tool contract).
 * Package-visible, next to [parseDescribeResult]: the object stays
 * under detekt's function-count threshold.
 */
private val RESPONSE_MEMBERS = setOf("jsonrpc", "id", "result", "error")

private val ERROR_MEMBERS = setOf("code", "message", "data")

// A present isError must be a boolean: it previously
// defaulted to false when it was anything else, so a tool
// error flagged "true", 1, or null read its error text as a
// transcript, description, translation, summary, or speech
// instead of an error. A missing member stays tolerated
// for servers that omit it on success. Shared by every
// buffered tools/call result parser; the streaming speak
// parser judges the same way.
private fun toolResultIsError(obj: JsonValue.JsonObject): Boolean {
    val raw = obj.entries["isError"] ?: return false
    return (raw as? JsonValue.JsonBoolean)?.value
        ?: throw McpProtocolException("Tool result isError is not a boolean")
}

private fun requireResponseMembers(obj: JsonValue.JsonObject) {
    if (obj.entries.containsKey("method") || obj.entries.containsKey("params")) {
        throw McpProtocolException("Server reply is request-shaped")
    }
    if (obj.entries.keys.any { it !in RESPONSE_MEMBERS }) {
        throw McpProtocolException("Server reply has an unknown member")
    }
}

fun buildDescribeArguments(
    imageBase64: String,
    mimeType: String,
): String = """{"image_base64":${jsonString(imageBase64)},"mime_type":${jsonString(mimeType)}}"""

/**
 * Stream a `tools/call` JSON-RPC request for `transcribe_audio` directly to [out],
 * Base64-encoding [audioInput] on the fly without buffering the full payload in memory.
 * Produces the exact same wire format as [McpJsonRpc.buildToolsCall] with
 * [McpJsonRpc.buildTranscribeArguments].
 */
fun writeTranscribeToolsCall(
    out: OutputStream,
    id: Int,
    audioInput: InputStream,
    mimeType: String,
    language: String?,
) {
    val languagePart = if (language.isNullOrBlank()) "" else ""","language":${jsonString(language)}"""
    val trailing = ""","mime_type":${jsonString(mimeType)}$languagePart"""
    writeBase64ToolsCall(
        out = out,
        id = id,
        toolName = McpJsonRpc.TOOL_TRANSCRIBE_AUDIO,
        base64FieldName = "audio_base64",
        rawInput = audioInput,
        trailingArgumentsJson = trailing,
    )
}

/**
 * Stream a `tools/call` JSON-RPC request for `describe_image` directly to [out],
 * Base64-encoding [imageInput] on the fly without buffering the full payload in memory.
 * Produces the exact same wire format as [McpJsonRpc.buildToolsCall] with
 * [buildDescribeArguments].
 */
fun writeDescribeToolsCall(
    out: OutputStream,
    id: Int,
    imageInput: InputStream,
    mimeType: String,
) {
    val trailing = ""","mime_type":${jsonString(mimeType)}"""
    writeBase64ToolsCall(
        out = out,
        id = id,
        toolName = McpJsonRpc.TOOL_DESCRIBE_IMAGE,
        base64FieldName = "image_base64",
        rawInput = imageInput,
        trailingArgumentsJson = trailing,
    )
}

private const val STREAM_BUFFER_BYTES = 16 * 1024

/**
 * Stream a `speak_text` JSON-RPC response (plain JSON or SSE) from [input]
 * directly into [audioOut] without buffering the full response or decoded audio
 * in memory.
 */
fun parseSpeakStreamResponse(
    input: InputStream,
    audioOut: OutputStream,
    expectedId: Int? = null,
): SpeakStreamResponse = parseSpeakStream(input, audioOut, expectedId)

private fun writeBase64ToolsCall(
    out: OutputStream,
    id: Int,
    toolName: String,
    base64FieldName: String,
    rawInput: InputStream,
    trailingArgumentsJson: String,
) {
    val prefix =
        """{"jsonrpc":"2.0","id":$id,"method":"tools/call","params":""" +
            """{"name":${jsonString(toolName)},"arguments":{"$base64FieldName":""""
    val suffix = """"$trailingArgumentsJson}}}"""
    out.write(prefix.toByteArray(Charsets.UTF_8))
    // Base64 uses only ASCII characters that need no JSON escaping; wrap a
    // non-closing stream so closing the encoder flushes trailing '=' padding
    // before the JSON suffix is written.
    Base64.getEncoder().wrap(NonClosingOutputStream(out)).use { base64Out ->
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        while (true) {
            val read = rawInput.read(buffer)
            if (read == -1) break
            base64Out.write(buffer, 0, read)
        }
    }
    out.write(suffix.toByteArray(Charsets.UTF_8))
    out.flush()
}

private class NonClosingOutputStream(
    out: OutputStream,
) : FilterOutputStream(out) {
    override fun write(
        b: ByteArray,
        off: Int,
        len: Int,
    ) {
        out.write(b, off, len)
    }

    override fun close() {
        out.flush()
    }
}

/**
 * Read a `tools/call` result for `describe_image`: one `text` content
 * block whose text is `{"description"}` JSON — or a bare description
 * (the STT leniency, deliberately: a server returning a bare description
 * still works). Package-visible, next to [parseDescribeText]: the object
 * stays under detekt's function-count threshold.
 */
fun parseDescribeResult(result: JsonValue): VisionResult {
    val obj = result as? JsonValue.JsonObject ?: throw McpProtocolException("Tool result is not an object")
    val isError = toolResultIsError(obj)
    val text = extractToolText(obj)
    if (isError) return VisionResult(description = "", isError = true, errorText = boundedToolErrorText(text))
    return parseDescribeText(text)
}

/**
 * Arguments object for `translate_text` (see the tool contract).
 * Package-visible, next to [parseTranslateResult]: the object stays
 * under detekt's function-count threshold, and the tests call this
 * builder directly (the 5c pattern for `describe_image`).
 */
fun buildTranslateArguments(
    text: String,
    targetLanguage: String,
): String = """{"text":${jsonString(text)},"target_language":${jsonString(targetLanguage)}}"""

/**
 * Read a `tools/call` result for `translate_text`: one `text` content
 * block whose text is `{"translation", "source_language"}` JSON — or a
 * bare translation (the STT/vision leniency, deliberately: a server
 * returning a bare translation still works). Package-visible, next to
 * [parseTranslateText]: the object stays under detekt's function-count
 * threshold.
 */
fun parseTranslateResult(result: JsonValue): TranslationResult {
    val obj = result as? JsonValue.JsonObject ?: throw McpProtocolException("Tool result is not an object")
    val isError = toolResultIsError(obj)
    val text = extractToolText(obj)
    if (isError) return TranslationResult(translation = "", sourceLanguage = null, isError = true, errorText = boundedToolErrorText(text))
    return parseTranslateText(text)
}

/**
 * Arguments object for `summarize_text` (see the tool contract).
 * Package-visible, next to [parseSummarizeResult]: the object stays
 * under detekt's function-count threshold, and the tests call this
 * builder directly (the 5c/5d pattern).
 */
fun buildSummarizeArguments(text: String): String = """{"text":${jsonString(text)}}"""

/**
 * Read a `tools/call` result for `summarize_text`: one `text` content
 * block whose text is `{"summary"}` JSON — or a bare summary (the
 * STT/vision/translate leniency, deliberately: a server returning a bare
 * summary still works). Package-visible, next to [parseSummarizeText]:
 * the object stays under detekt's function-count threshold.
 */
fun parseSummarizeResult(result: JsonValue): SummaryResult {
    val obj = result as? JsonValue.JsonObject ?: throw McpProtocolException("Tool result is not an object")
    val isError = toolResultIsError(obj)
    val text = extractToolText(obj)
    if (isError) return SummaryResult(summary = "", isError = true, errorText = boundedToolErrorText(text))
    return parseSummarizeText(text)
}

private fun isTextBlock(value: JsonValue): Boolean {
    val obj = value as? JsonValue.JsonObject ?: return false
    return (obj.entries["type"] as? JsonValue.JsonString)?.value == "text"
}

/** A JSON string literal for [value], with escaping. File-private: only the builders above use it. */
private fun jsonString(value: String): String = "\"${McpJsonRpc.jsonEscape(value)}\""

// Error text is bound for a failure dialog, so it is capped
// the way the streaming parser caps it (RPC message at its
// small-string limit, tool error text at its error-text
// limit): this parser returned the whole string, so a server
// could put megabytes of error in front of the user. Only
// error display text is capped; transcripts, descriptions,
// translations, and summaries pass through whole. Truncation
// never leaves a lone high surrogate behind.
private const val MAX_RESPONSE_ID_CHARS = 128
private const val MAX_RPC_ERROR_MESSAGE_CHARS = 1024
private const val MAX_TOOL_ERROR_TEXT_CHARS = 4096

private fun boundedToolErrorText(text: String): String = boundedErrorDisplay(text, MAX_TOOL_ERROR_TEXT_CHARS)

private fun boundedErrorDisplay(
    text: String,
    maxChars: Int,
): String {
    if (text.length <= maxChars) return text
    val capped = text.take(maxChars)
    return if (capped.last().isHighSurrogate()) capped.dropLast(1) else capped
}

/** The `text` of the first `text` content block in a `tools/call` result. */
private fun extractToolText(result: JsonValue.JsonObject): String {
    val content =
        result.entries["content"] as? JsonValue.JsonArray
            ?: throw McpProtocolException("Tool result has no content")
    val textBlock =
        content.items.firstOrNull { isTextBlock(it) } as? JsonValue.JsonObject
            ?: throw McpProtocolException("Tool result has no text block")
    return (textBlock.entries["text"] as? JsonValue.JsonString)?.value
        ?: throw McpProtocolException("Tool result text block has no text")
}

// Inner tool-text JSON, or null when the text is not JSON
// (the bare-text leniency). One leading BOM is stripped,
// as in parseResponse: ahead of the inner object it hid
// the JSON, so transcript/translate/summarize/describe
// showed the literal JSON as bare text and speak failed
// as not JSON. A BOM anywhere else stays malformed, and
// bare text itself is returned to callers untouched.
private fun parseInnerToolText(text: String): JsonValue? =
    try {
        JsonParser(text.trimStart { it in " \t\r\n" }.removePrefix("\uFEFF")).parse()
    } catch (ignored: McpProtocolException) {
        null
    }

/**
 * Parse the text of a `transcribe_audio` result into [SttResult].
 * A JSON `{"transcript", "language"}` wins; otherwise the bare
 * text *is* the transcript. An inner JSON object without a
 * string `transcript` throws [McpProtocolException], like the
 * translate/summarize/describe parsers: it previously fell back
 * to the raw text, so `{"transcript":123}` was inserted into
 * the message as literal JSON. An inner JSON array throws the
 * same way in all four parsers; number/boolean/quoted-string
 * text stays bare (plausible spoken words).
 */
private fun parseTranscriptText(text: String): SttResult {
    val parsed = parseInnerToolText(text)
    val obj = parsed as? JsonValue.JsonObject
    if (obj != null) {
        val transcript =
            (obj.entries["transcript"] as? JsonValue.JsonString)?.value
                ?: throw McpProtocolException("Transcript is empty")
        val language = parseLanguageMetadata((obj.entries["language"] as? JsonValue.JsonString)?.value)
        return SttResult(transcript = transcript, language = language, isError = false, errorText = null)
    }
    if (parsed is JsonValue.JsonArray) throw McpProtocolException("Transcript is empty")
    return SttResult(transcript = text, language = null, isError = false, errorText = null)
}

/**
 * Parse the JSON text of a `translate_text` result into [TranslationResult].
 * A JSON `{"translation", "source_language"}` wins; otherwise the bare
 * text *is* the translation. Throws [McpProtocolException] on a missing
 * or blank translation — an empty translation is not a translation. A
 * present-but-blank `source_language` reads as null.
 */
private fun parseTranslateText(text: String): TranslationResult {
    val parsed = parseInnerToolText(text)
    val obj = parsed as? JsonValue.JsonObject
    if (obj != null) {
        val translation =
            (obj.entries["translation"] as? JsonValue.JsonString)?.value
                ?: throw McpProtocolException("Translation is empty")
        if (translation.isBlank()) throw McpProtocolException("Translation is empty")
        val sourceLanguage = parseLanguageMetadata((obj.entries["source_language"] as? JsonValue.JsonString)?.value)
        return TranslationResult(translation = translation, sourceLanguage = sourceLanguage, isError = false, errorText = null)
    }
    if (parsed is JsonValue.JsonArray) throw McpProtocolException("Translation is empty")
    if (text.isBlank()) throw McpProtocolException("Translation is empty")
    return TranslationResult(translation = text, sourceLanguage = null, isError = false, errorText = null)
}

/**
 * Parse the JSON text of a `summarize_text` result into [SummaryResult].
 * A JSON `{"summary"}` wins; otherwise the bare text *is* the summary.
 * Throws [McpProtocolException] on a missing or blank summary — an empty
 * summary is not a summary.
 */
private fun parseSummarizeText(text: String): SummaryResult {
    val parsed = parseInnerToolText(text)
    val obj = parsed as? JsonValue.JsonObject
    if (obj != null) {
        val summary =
            (obj.entries["summary"] as? JsonValue.JsonString)?.value
                ?: throw McpProtocolException("Summary is empty")
        if (summary.isBlank()) throw McpProtocolException("Summary is empty")
        return SummaryResult(summary = summary, isError = false, errorText = null)
    }
    if (parsed is JsonValue.JsonArray) throw McpProtocolException("Summary is empty")
    if (text.isBlank()) throw McpProtocolException("Summary is empty")
    return SummaryResult(summary = text, isError = false, errorText = null)
}

/**
 * Parse the JSON text of a `describe_image` result into [VisionResult].
 * A JSON `{"description"}` wins; otherwise the bare text *is* the
 * description. Throws [McpProtocolException] on a missing or blank
 * description — an empty description is not a description.
 */
private fun parseDescribeText(text: String): VisionResult {
    val parsed = parseInnerToolText(text)
    val obj = parsed as? JsonValue.JsonObject
    if (obj != null) {
        val description =
            (obj.entries["description"] as? JsonValue.JsonString)?.value
                ?: throw McpProtocolException("Image description is empty")
        if (description.isBlank()) throw McpProtocolException("Image description is empty")
        return VisionResult(description = description, isError = false, errorText = null)
    }
    if (parsed is JsonValue.JsonArray) throw McpProtocolException("Image description is empty")
    if (text.isBlank()) throw McpProtocolException("Image description is empty")
    return VisionResult(description = text, isError = false, errorText = null)
}

/**
 * Parse the JSON text of a `speak_text` result into [TtsResult].
 * Throws [McpProtocolException] on a missing or empty `audio_base64`
 * or audio that is not valid base64 — a corrupt reply must never
 * crash the caller, and zero bytes is not speech.
 */
private fun parseSpeakText(text: String): TtsResult {
    val parsed = parseInnerToolText(text)
    val obj = parsed as? JsonValue.JsonObject ?: throw McpProtocolException("Speech result is not JSON")
    val audioBase64 =
        (obj.entries["audio_base64"] as? JsonValue.JsonString)?.value
            ?: throw McpProtocolException("Speech result has no audio")
    val audioBytes =
        try {
            Base64.getDecoder().decode(audioBase64)
        } catch (ignored: IllegalArgumentException) {
            throw McpProtocolException("Speech result audio is not valid base64")
        }
    if (audioBytes.isEmpty()) throw McpProtocolException("Speech result has no audio")
    val mimeType = parseMimeType((obj.entries["mime_type"] as? JsonValue.JsonString)?.value)
    val durationSeconds = parseDurationSeconds((obj.entries["duration_seconds"] as? JsonValue.JsonNumber)?.raw)
    return TtsResult(audioBytes = audioBytes, mimeType = mimeType, durationSeconds = durationSeconds, isError = false, errorText = null)
}

/**
 * A speech duration the UI can show, or null. The field is optional
 * metadata, so a value no clock can show — overflow to Infinity
 * (`1e999` is a legal JSON number) or a negative length — reads as
 * absent, like a non-number, instead of poisoning the result; the
 * audio itself is unaffected. Shared by the buffered and streaming
 * speak parsers so both judge the same reply the same way.
 */
internal fun parseDurationSeconds(raw: String?): Double? = raw?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

/**
 * A speech mime type, or null. The streaming parser caps the field
 * at its small-string limit and reads anything past it as absent
 * (a truncated prefix is not the type the server sent); this plain
 * parser returned the string whole, so the same reply judged
 * differently by shape and the player could be handed a
 * megabyte-long "type". Past the same cap it reads as absent,
 * like a non-string; a blank type is no type at all and also
 * reads as absent, like a blank language (slice 761). The
 * audio itself is unaffected.
 */
private const val MAX_MIME_TYPE_CHARS = 1024

private fun parseMimeType(raw: String?): String? = raw?.takeIf { it.isNotBlank() && it.length <= MAX_MIME_TYPE_CHARS }

/**
 * A language code for display, or null. Like [parseMimeType] it is
 * short metadata, but `language` and `source_language` passed
 * through whole, so a server could hand the UI a megabyte-long
 * "language"; a blank STT language also stayed blank while a
 * blank `source_language` already read as absent. Past the same
 * cap, or blank, it reads as absent like a non-string; the
 * transcript/translation itself is unaffected.
 */
private fun parseLanguageMetadata(raw: String?): String? = raw?.takeIf { it.isNotBlank() && it.length <= MAX_MIME_TYPE_CHARS }

/**
 * Recursive-descent JSON parser for the small responses this layer reads.
 * Throws [McpProtocolException] on malformed input; depth-capped so a
 * hostile reply cannot blow the stack.
 */
private const val MAX_JSON_DEPTH = 64
private const val MAX_JSON_NUMBER_LENGTH = 64

private class JsonParser(
    private val text: String,
) {
    private var pos = 0

    fun parse(): JsonValue {
        skipWhitespace()
        val value = parseValue(depth = 0)
        skipWhitespace()
        if (pos != text.length) throw McpProtocolException("Unexpected data after JSON value")
        return value
    }

    private fun parseValue(depth: Int): JsonValue {
        if (depth > MAX_JSON_DEPTH) throw McpProtocolException("JSON is nested too deep")
        if (pos >= text.length) throw McpProtocolException("Unexpected end of JSON")
        return when (val ch = text[pos]) {
            '{' -> parseObject(depth)
            '[' -> parseArray(depth)
            '"' -> JsonValue.JsonString(parseString())
            't' -> parseLiteral("true", JsonValue.JsonBoolean(true))
            'f' -> parseLiteral("false", JsonValue.JsonBoolean(false))
            'n' -> parseLiteral("null", JsonValue.JsonNull)
            else -> {
                if (ch == '-' || ch in '0'..'9') parseNumber() else throw McpProtocolException("Unexpected character in JSON")
            }
        }
    }

    private fun parseObject(depth: Int): JsonValue.JsonObject {
        pos++
        val entries = mutableMapOf<String, JsonValue>()
        skipWhitespace()
        if (consume('}')) return JsonValue.JsonObject(entries)
        while (true) {
            skipWhitespace()
            if (pos >= text.length || text[pos] != '"') throw McpProtocolException("Expected a key in JSON object")
            val key = parseString()
            skipWhitespace()
            if (!consume(':')) throw McpProtocolException("Expected ':' in JSON object")
            skipWhitespace()
            // A repeated member name (compared after escape decoding, so
            // "id" and "\u0069d" collide) previously overwrote the first
            // value silently: a reply carrying two "result" or "error"
            // members was read as whichever came last. Reject instead;
            // sibling objects may still reuse names.
            if (entries.containsKey(key)) throw McpProtocolException("Duplicate member in JSON object")
            entries[key] = parseValue(depth + 1)
            skipWhitespace()
            if (consume('}')) return JsonValue.JsonObject(entries)
            if (!consume(',')) throw McpProtocolException("Expected ',' or '}' in JSON object")
        }
    }

    private fun parseArray(depth: Int): JsonValue.JsonArray {
        pos++
        val items = mutableListOf<JsonValue>()
        skipWhitespace()
        if (consume(']')) return JsonValue.JsonArray(items)
        while (true) {
            skipWhitespace()
            items.add(parseValue(depth + 1))
            skipWhitespace()
            if (consume(']')) return JsonValue.JsonArray(items)
            if (!consume(',')) throw McpProtocolException("Expected ',' or ']' in JSON array")
        }
    }

    private fun parseString(): String {
        pos++
        val start = pos
        while (pos < text.length) {
            val ch = text[pos]
            when {
                ch == '"' -> {
                    val value = text.substring(start, pos)
                    pos++
                    return requirePairedSurrogates(value)
                }
                ch == '\\' -> return parseEscapedString(start, pos)
                ch.code < 0x20 -> throw McpProtocolException("Unescaped control character in JSON string")
                else -> pos++
            }
        }
        throw McpProtocolException("Unterminated JSON string")
    }

    private fun parseEscapedString(
        start: Int,
        firstEscape: Int,
    ): String {
        val endQuote = findClosingQuote(firstEscape)
        val out = StringBuilder(endQuote - start)
        if (firstEscape > start) {
            out.append(text, start, firstEscape)
        }
        pos = firstEscape
        var runStart = pos
        while (pos < endQuote) {
            val ch = text[pos]
            if (ch == '\\') {
                if (pos > runStart) out.append(text, runStart, pos)
                pos++
                out.append(parseEscape())
                runStart = pos
            } else {
                if (ch.code < 0x20) throw McpProtocolException("Unescaped control character in JSON string")
                pos++
            }
        }
        if (pos > runStart) out.append(text, runStart, pos)
        pos = endQuote + 1
        return requirePairedSurrogates(out.toString())
    }

    private fun findClosingQuote(from: Int): Int {
        var i = from
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '"' -> return i
                ch == '\\' -> i += 2
                ch.code < 0x20 -> throw McpProtocolException("Unescaped control character in JSON string")
                else -> i++
            }
        }
        throw McpProtocolException("Unterminated JSON string")
    }

    private fun parseEscape(): Char {
        if (pos >= text.length) throw McpProtocolException("Unterminated JSON escape")
        return when (val esc = text[pos++]) {
            '"' -> '"'
            '\\' -> '\\'
            '/' -> '/'
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> parseUnicodeEscape()
            else -> throw McpProtocolException("Bad escape in JSON string: \\$esc")
        }
    }

    private fun parseUnicodeEscape(): Char {
        if (pos + 4 > text.length) throw McpProtocolException("Bad unicode escape in JSON string")
        val hex = text.substring(pos, pos + 4)
        // toIntOrNull(16) alone accepts a leading sign, so a malformed
        // "\u+041" decoded as 'A' and "\u-001" wrapped to U+FFFF. JSON
        // allows exactly four hex digits (RFC 8259 section 7); judge
        // the digits, not the parse.
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            throw McpProtocolException("Bad unicode escape in JSON string")
        }
        pos += 4
        return hex.toInt(16).toChar()
    }

    /**
     * A lone surrogate (from a `\uD800`-style escape with no following
     * low-surrogate escape, or a raw unpaired code unit) is not a
     * character: it cannot be encoded as UTF-8, so it would surface
     * downstream as replacement text in a transcript or summary. The
     * server-side relay guard rejects this in slice 729; the client
     * parser accepted any `\uXXXX` escape. Validate the decoded string
     * so raw/escaped combinations pair up the same way.
     */
    private fun requirePairedSurrogates(value: String): String {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch.isHighSurrogate() -> {
                    if (i + 1 >= value.length || !value[i + 1].isLowSurrogate()) {
                        throw McpProtocolException("Unpaired surrogate in JSON string")
                    }
                    i += 2
                }
                ch.isLowSurrogate() -> throw McpProtocolException("Unpaired surrogate in JSON string")
                else -> i++
            }
        }
        return value
    }

    /**
     * Strict JSON number grammar (RFC 8259 §6): an optional minus, an int
     * part with no leading zeros, and optional fraction/exponent parts that
     * each require at least one digit. The previous scan accepted any run
     * of digits and `.eE+-`, so a malformed reply carrying `01`, `1.`,
     * `1e`, `-.5`, or `1+2` parsed as if well-formed. Digits are the
     * ASCII `0`..`9` only: `Char.isDigit()` also accepts Arabic-Indic
     * and fullwidth digits, so one trailing an ASCII digit in the int,
     * fraction, or exponent part was consumed into the token here
     * while the speak-stream parser rejects it.
     *
     * The token length is capped too: an unbounded digit run was kept
     * verbatim as the number's raw text, so a hostile reply could park
     * an arbitrarily long token in an id or error code (the server-side
     * relay guard caps number tokens at the same 64 chars, slice 731).
     * No real id, error code, or duration needs more.
     */
    private fun parseNumber(): JsonValue.JsonNumber {
        val start = pos
        consume('-')
        parseNumberIntPart()
        if (consume('.')) requireDigits()
        parseNumberExponent()
        if (pos - start > MAX_JSON_NUMBER_LENGTH) throw McpProtocolException("Number in JSON is too long")
        return JsonValue.JsonNumber(text.substring(start, pos))
    }

    private fun parseNumberIntPart() {
        when {
            pos < text.length && text[pos] == '0' -> {
                pos++
                if (pos < text.length && text[pos] in '0'..'9') throw McpProtocolException("Bad number in JSON")
            }
            pos < text.length && text[pos] in '1'..'9' -> skipDigits()
            else -> throw McpProtocolException("Bad number in JSON")
        }
    }

    private fun parseNumberExponent() {
        if (pos >= text.length || (text[pos] != 'e' && text[pos] != 'E')) return
        pos++
        if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
        requireDigits()
    }

    private fun skipDigits() {
        while (pos < text.length && text[pos] in '0'..'9') pos++
    }

    private fun requireDigits() {
        val digitsStart = pos
        skipDigits()
        if (pos == digitsStart) throw McpProtocolException("Bad number in JSON")
    }

    private fun parseLiteral(
        literal: String,
        value: JsonValue,
    ): JsonValue {
        if (!text.startsWith(literal, pos)) throw McpProtocolException("Bad literal in JSON")
        pos += literal.length
        return value
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\r\n") pos++
    }

    private fun consume(expected: Char): Boolean {
        if (pos < text.length && text[pos] == expected) {
            pos++
            return true
        }
        return false
    }
}
