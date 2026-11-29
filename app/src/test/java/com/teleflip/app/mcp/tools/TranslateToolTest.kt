package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.FakeMcpTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpHttpResponse
import com.teleflip.app.mcp.McpTranslateHelper
import com.teleflip.app.mcp.TranslationOutcome
import com.teleflip.app.mcp.initializeResponse
import com.teleflip.app.mcp.translateSuccessResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslateToolTest {
    private val config = McpConfig("https://example.com", "token-1", true)

    @Test
    fun testBlankTextIsToolError() {
        runBlocking {
            val transport = FakeMcpTransport { throw IllegalStateException("must not be called") }
            val outcome = translateMessageText(McpClient(transport, config), "   ")
            assertEquals(TranslationOutcome.Failure(McpFailure.ToolError("Nothing to translate")), outcome)
        }
    }

    @Test
    fun testTooLongTextIsToolError() {
        runBlocking {
            val transport = FakeMcpTransport { throw IllegalStateException("must not be called") }
            val outcome = translateMessageText(McpClient(transport, config), "x".repeat(McpTranslateHelper.MAX_TRANSLATE_CHARS + 1))
            assertEquals(TranslationOutcome.Failure(McpFailure.ToolError("Message too long to translate")), outcome)
        }
    }

    @Test
    fun testSuccessReturnsTranslation() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> translateSuccessResponse("Hello, how are you?", "es")
                    }
                }
            val outcome = translateMessageText(McpClient(transport, config), "Hola, ¿cómo estás?")
            val success = outcome as TranslationOutcome.Success
            assertEquals("Hello, how are you?", success.result.translation)
            assertEquals("es", success.result.sourceLanguage)
        }
    }

    @Test
    fun testNeverThrowsOnTransportFailure() {
        runBlocking {
            val transport = FakeMcpTransport { throw java.io.IOException("down") }
            val outcome = translateMessageText(McpClient(transport, config), "hola")
            assertTrue(outcome is TranslationOutcome.Failure)
        }
    }
}
