package com.teleflip.app.mcp

import com.teleflip.app.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `translate_text` builders/parsers (Phase 5d). Split from
 * [McpJsonRpcTest]: one class holds at most 40 functions under the
 * repo's detekt config, and the translate tests alone are ten.
 */
class McpJsonRpcTranslateTest {
    @Test
    fun testBuildTranslateArgumentsShape() {
        val arguments = buildTranslateArguments("Hola, ¿cómo estás?", "en")
        assertEquals("""{"text":"Hola, ¿cómo estás?","target_language":"en"}""", arguments)
    }

    @Test
    fun testBuildTranslateArgumentsEscapesText() {
        val arguments = buildTranslateArguments("say \"hi\"\nnow", "en")
        assertTrue(arguments.contains("\"text\":\"say \\\"hi\\\"\\nnow\""))
        assertTrue(arguments.contains("\"target_language\":\"en\""))
    }

    @Test
    fun testParseTranslateResultHappyPath() {
        val result = speakResult("""{"translation":"Hello, how are you?","source_language":"es"}""", isError = false)
        val parsed = parseTranslateResult(result)
        assertFalse(parsed.isError)
        assertNull(parsed.errorText)
        assertEquals("Hello, how are you?", parsed.translation)
        assertEquals("es", parsed.sourceLanguage)
    }

    @Test
    fun testParseTranslateResultSourceLanguageAbsentIsNull() {
        val result = speakResult("""{"translation":"Hello"}""", isError = false)
        val parsed = parseTranslateResult(result)
        assertEquals("Hello", parsed.translation)
        assertNull(parsed.sourceLanguage)
    }

    @Test
    fun testParseTranslateResultBlankSourceLanguageIsNull() {
        val result = speakResult("""{"translation":"Hello","source_language":"  "}""", isError = false)
        val parsed = parseTranslateResult(result)
        assertEquals("Hello", parsed.translation)
        assertNull(parsed.sourceLanguage)
    }

    @Test
    fun testParseTranslateResultIsError() {
        val result = speakResult("translation isn't set up on this server yet", isError = true)
        val parsed = parseTranslateResult(result)
        assertTrue(parsed.isError)
        assertEquals("translation isn't set up on this server yet", parsed.errorText)
        assertEquals("", parsed.translation)
        assertNull(parsed.sourceLanguage)
    }

    @Test
    fun testParseTranslateResultBareTextFallback() {
        val result = speakResult("Hello, how are you?", isError = false)
        val parsed = parseTranslateResult(result)
        assertFalse(parsed.isError)
        assertEquals("Hello, how are you?", parsed.translation)
        assertNull(parsed.sourceLanguage)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseTranslateResultRejectsMissingTranslation() {
        val result = speakResult("""{"something_else":"x"}""", isError = false)
        parseTranslateResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseTranslateResultRejectsBlankTranslation() {
        val result = speakResult("""{"translation":"   ","source_language":"es"}""", isError = false)
        parseTranslateResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseTranslateResultRejectsBlankBareText() {
        val result = speakResult("   ", isError = false)
        parseTranslateResult(result)
    }

    private fun speakResult(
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
