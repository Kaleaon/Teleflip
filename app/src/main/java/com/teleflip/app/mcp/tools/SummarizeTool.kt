package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpSummarizeHelper
import com.teleflip.app.mcp.SummarizeOutcome

/**
 * Send one message text to the `summarize_text` tool (Phase 5e).
 *
 * Thin wrapper: the blank / length guards live here; the transport,
 * handshake and parsing live in [McpClient]. Never throws — a blank or
 * over-long text comes back as a [McpFailure.ToolError] carrying the
 * plain-language line the caller shows. The cap is 4000 characters, not
 * the other tools' 1000: a Telegram message caps at 4096, and
 * summarisation only earns its keep on long text.
 */
suspend fun summarizeMessageText(
    client: McpClient,
    text: String,
): SummarizeOutcome {
    if (text.isBlank()) {
        return SummarizeOutcome.Failure(McpFailure.ToolError("Nothing to summarise"))
    }
    if (McpSummarizeHelper.isTooLong(text)) {
        return SummarizeOutcome.Failure(McpFailure.ToolError("Message too long to summarise"))
    }
    return client.summarizeText(text)
}
