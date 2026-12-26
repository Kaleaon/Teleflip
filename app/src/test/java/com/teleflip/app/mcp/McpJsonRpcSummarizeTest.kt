package com.teleflip.app.mcp

import com.teleflip.app.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `summarize_text` builders/parsers (Phase 5e). Split from
 * [McpJsonRpcTest]: one class holds at most 40 functions under the
 * repo's detekt config, and the summarize tests alone are ten.
 */
class McpJsonRpcSummarizeTest {
    @Test
    fun testBuildSummarizeArgumentsShape() {
        val arguments = buildSummarizeArguments("A long message to summarise.")
        assertEquals("""{"text":"A long message to summarise."}""", arguments)
    }

    @Test
    fun testBuildSummarizeArgumentsEscapesText() {
        val arguments = buildSummarizeArguments("say \"hi\"\nnow")
        assertTrue(arguments.contains("\"text\":\"say \\\"hi\\\"\\nnow\""))
    }

    @Test
    fun testParseSummarizeResultHappyPath() {
        val result = summarizeResult("""{"summary":"TeleFlip is a keypad Telegram client."}""", isError = false)
        val parsed = parseSummarizeResult(result)
        assertFalse(parsed.isError)
        assertNull(parsed.errorText)
        assertEquals("TeleFlip is a keypad Telegram client.", parsed.summary)
    }

    @Test
    fun testParseSummarizeResultIsError() {
        val result = summarizeResult("summarisation isn't set up on this server yet", isError = true)
        val parsed = parseSummarizeResult(result)
        assertTrue(parsed.isError)
        assertEquals("summarisation isn't set up on this server yet", parsed.errorText)
        assertEquals("", parsed.summary)
    }

    @Test
    fun testParseSummarizeResultBareTextFallback() {
        val result = summarizeResult("TeleFlip is a keypad Telegram client.", isError = false)
        val parsed = parseSummarizeResult(result)
        assertFalse(parsed.isError)
        assertEquals("TeleFlip is a keypad Telegram client.", parsed.summary)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseSummarizeResultRejectsMissingSummary() {
        val result = summarizeResult("""{"something_else":"x"}""", isError = false)
        parseSummarizeResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseSummarizeResultRejectsBlankSummary() {
        val result = summarizeResult("""{"summary":"   "}""", isError = false)
        parseSummarizeResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseSummarizeResultRejectsBlankBareText() {
        val result = summarizeResult("   ", isError = false)
        parseSummarizeResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseSummarizeResultRejectsNoContent() {
        val result = JsonValue.JsonObject(mapOf("isError" to JsonValue.JsonBoolean(false)))
        parseSummarizeResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseSummarizeResultRejectsNoTextBlock() {
        val result =
            JsonValue.JsonObject(
                mapOf(
                    "content" to
                        JsonValue.JsonArray(
                            listOf(
                                JsonValue.JsonObject(
                                    mapOf(
                                        "type" to JsonValue.JsonString("image"),
                                        "text" to JsonValue.JsonString("x"),
                                    ),
                                ),
                            ),
                        ),
                    "isError" to JsonValue.JsonBoolean(false),
                ),
            )
        parseSummarizeResult(result)
    }

    private fun summarizeResult(
        text: String,
        isError: Boolean,
    ): JsonValue.JsonObject =
        JsonValue.JsonObject(
            mapOf(
                "content" to
                    JsonValue.JsonArray(
                        listOf(
                            JsonValue.JsonObject(
                                mapOf(
                                    "type" to JsonValue.JsonString("text"),
                                    "text" to JsonValue.JsonString(text),
                                ),
                            ),
                        ),
                    ),
                "isError" to JsonValue.JsonBoolean(isError),
            ),
        )
}
