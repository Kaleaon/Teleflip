package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpTtsHelper
import com.teleflip.app.mcp.TtsOutcome

/**
 * Send one message text to the `speak_text` tool.
 *
 * Thin wrapper: the blank / length guards live here; the transport,
 * handshake and result parsing live in [McpClient]. Never throws — a
 * blank or over-long text comes back as a [McpFailure.ToolError]
 * carrying the plain-language line the caller shows.
 */
suspend fun speakText(
    client: McpClient,
    text: String,
): TtsOutcome {
    if (text.isBlank()) {
        return TtsOutcome.Failure(McpFailure.ToolError("Nothing to read aloud"))
    }
    if (McpTtsHelper.isTooLong(text)) {
        return TtsOutcome.Failure(McpFailure.ToolError("Message too long to read aloud"))
    }
    return try {
        client.speakText(text)
    } catch (ignored: OutOfMemoryError) {
        TtsOutcome.Failure(McpFailure.ToolError("Not enough memory to read aloud"))
    }
}
