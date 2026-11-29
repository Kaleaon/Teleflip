package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpTranslateHelper
import com.teleflip.app.mcp.TranslationOutcome

/**
 * Send one message text to the `translate_text` tool (Phase 5d).
 *
 * Thin wrapper: the blank / length guards live here; the transport,
 * handshake and parsing live in [McpClient]. Never throws — a blank or
 * over-long text comes back as a [McpFailure.ToolError] carrying the
 * plain-language line the caller shows. Target language is always
 * `"en"` in v1; it is a parameter of [McpClient.translateText], not of
 * the wrapper.
 */
suspend fun translateMessageText(
    client: McpClient,
    text: String,
): TranslationOutcome {
    if (text.isBlank()) {
        return TranslationOutcome.Failure(McpFailure.ToolError("Nothing to translate"))
    }
    if (McpTranslateHelper.isTooLong(text)) {
        return TranslationOutcome.Failure(McpFailure.ToolError("Message too long to translate"))
    }
    return client.translateText(text)
}
