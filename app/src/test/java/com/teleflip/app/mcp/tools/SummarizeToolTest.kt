package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.FakeMcpTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpHttpResponse
import com.teleflip.app.mcp.McpSummarizeHelper
import com.teleflip.app.mcp.SummarizeOutcome
import com.teleflip.app.mcp.initializeResponse
import com.teleflip.app.mcp.summarizeSuccessResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SummarizeToolTest {
    private val config = McpConfig("https://example.com", "token-1", true)

    @Test
    fun testBlankTextIsToolError() {
        runBlocking {
            val transport = FakeMcpTransport { throw IllegalStateException("must not be called") }
            val outcome = summarizeMessageText(McpClient(transport, config), "   ")
            assertEquals(SummarizeOutcome.Failure(McpFailure.ToolError("Nothing to summarise")), outcome)
        }
    }

    @Test
    fun testTooLongTextIsToolError() {
        runBlocking {
            val transport = FakeMcpTransport { throw IllegalStateException("must not be called") }
            val outcome = summarizeMessageText(McpClient(transport, config), "x".repeat(McpSummarizeHelper.MAX_SUMMARIZE_CHARS + 1))
            assertEquals(SummarizeOutcome.Failure(McpFailure.ToolError("Message too long to summarise")), outcome)
        }
    }

    @Test
    fun testSuccessReturnsSummary() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> summarizeSuccessResponse("TeleFlip is a keypad Telegram client.")
                    }
                }
            val outcome = summarizeMessageText(McpClient(transport, config), "A long message about TeleFlip.")
            val success = outcome as SummarizeOutcome.Success
            assertEquals("TeleFlip is a keypad Telegram client.", success.result.summary)
        }
    }

    @Test
    fun testNeverThrowsOnTransportFailure() {
        runBlocking {
            val transport = FakeMcpTransport { throw java.io.IOException("down") }
            val outcome = summarizeMessageText(McpClient(transport, config), "a message")
            assertTrue(outcome is SummarizeOutcome.Failure)
        }
    }
}
