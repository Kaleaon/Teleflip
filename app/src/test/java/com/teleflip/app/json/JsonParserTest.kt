package com.teleflip.app.json

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class JsonParserTest {
    @Test
    fun parsesAllValueTypesAndPreservesObjectKeyOrder() {
        val input = """{"z":1,"a":"hello","m":true,"b":false,"n":null,"arr":[1,-2.5e3,{"k":"v"}]}"""
        val parsed = JsonParser.parse(input) as JsonValue.JsonObject
        assertEquals(listOf("z", "a", "m", "b", "n", "arr"), parsed.entries.keys.toList())
        assertEquals(JsonValue.JsonNumber("1"), parsed.entries["z"])
        assertEquals(JsonValue.JsonString("hello"), parsed.entries["a"])
        assertEquals(JsonValue.JsonBoolean(true), parsed.entries["m"])
        assertEquals(JsonValue.JsonBoolean(false), parsed.entries["b"])
        assertEquals(JsonValue.JsonNull, parsed.entries["n"])

        val plain = parsed.toPlainValue()
        assertEquals(listOf("z", "a", "m", "b", "n", "arr"), plain.keys.toList())
        assertEquals(1L, plain["z"])
        assertEquals("hello", plain["a"])
        assertEquals(true, plain["m"])
        assertEquals(false, plain["b"])
        assertNull(plain["n"])
        val arr = plain["arr"] as List<*>
        assertEquals(1L, arr[0])
        assertEquals(-2500.0, arr[1])
        assertEquals(mapOf("k" to "v"), arr[2])
    }

    @Test
    fun enforcesDepthLimitAt64And65Containers() {
        val depth64Empty = "[".repeat(64) + "]".repeat(64)
        val depth64WithValue = "[".repeat(64) + "42" + "]".repeat(64)
        JsonParser.parse(depth64Empty)
        JsonParser.parse(depth64WithValue)

        val depth65Closed = "[".repeat(65) + "]".repeat(65)
        val depth65Unclosed = "[".repeat(65)
        val depth65Mixed = "{\"a\":" + "[".repeat(64) + "]".repeat(64) + "}"
        for (input in listOf(depth65Closed, depth65Unclosed, depth65Mixed)) {
            val error = assertParseFails(input)
            assertEquals(JsonParseErrorKind.DEPTH_EXCEEDED, error.kind)
        }

        // Brackets inside strings never count toward depth.
        JsonParser.parse("{\"a\":\"" + "[".repeat(200) + "\"}")

        // Custom maxDepth is honored.
        JsonParser.parse("[[1]]", maxDepth = 2)
        val customError = assertParseFails("[[[1]]]", maxDepth = 2)
        assertEquals(JsonParseErrorKind.DEPTH_EXCEEDED, customError.kind)
    }

    @Test
    fun enforces64CharNumberLimitAndStrictNumberGrammar() {
        val digits64 = "1".repeat(64)
        val parsed = JsonParser.parse("""{"n":$digits64}""") as JsonValue.JsonObject
        assertEquals(JsonValue.JsonNumber(digits64), parsed.entries["n"])

        val validNumbers = listOf("0", "-0", "42", "-42", "0.25", "-1.5e3", "1E+2", "1e-0")
        for (num in validNumbers) {
            assertEquals(JsonValue.JsonNumber(num), JsonParser.parse(num))
        }

        val invalidNumbers =
            listOf(
                "${digits64}1",
                "-$digits64",
                "1e$digits64",
                "+1",
                "01",
                "-01",
                "1.",
                ".5",
                "-.5",
                "1e",
                "1e+",
                "1e-",
                "1+2",
                "--1",
                "-",
                "0x10",
                "NaN",
                "Infinity",
                "1\u0662",
                "1.\u0662",
                "1e\u0662",
                "1\uFF12",
            )
        for (bad in invalidNumbers) {
            val error = assertParseFails("""{"n":$bad}""")
            assertEquals("Expected SYNTAX for $bad", JsonParseErrorKind.SYNTAX, error.kind)
        }
    }

    @Test
    fun rejectsDuplicateKeysIncludingEscapedSpellings() {
        val topLevel = assertParseFails("""{"id":1,"method":"status","method":"command"}""")
        assertEquals(JsonParseErrorKind.DUPLICATE_MEMBER, topLevel.kind)
        assertEquals("method", topLevel.duplicateKey)

        val nested = assertParseFails("""{"a":{"x":1,"x":2}}""")
        assertEquals(JsonParseErrorKind.DUPLICATE_MEMBER, nested.kind)
        assertEquals("x", nested.duplicateKey)

        val escaped = assertParseFails("""{"id":1,"\u0069d":2}""")
        assertEquals(JsonParseErrorKind.DUPLICATE_MEMBER, escaped.kind)
        assertEquals("id", escaped.duplicateKey)

        // Sibling objects may reuse member names.
        val siblings = JsonParser.parse("""{"a":{"x":1},"b":{"x":2}}""") as JsonValue.JsonObject
        assertEquals(2, siblings.entries.size)
    }

    @Test
    fun validatesSurrogatesUnicodeEscapesAndControlChars() {
        val emoji = JsonParser.parse("""{"s":"\uD83D\uDE00"}""") as JsonValue.JsonObject
        assertEquals(JsonValue.JsonString("\uD83D\uDE00"), emoji.entries["s"])

        val simpleEscapes = JsonParser.parse("""{"s":"\"\\\/\b\f\n\r\t\u0041"}""") as JsonValue.JsonObject
        assertEquals(JsonValue.JsonString("\"\\/\b\u000C\n\r\tA"), simpleEscapes.entries["s"])

        val badStrings =
            listOf(
                """{"s":"\uD800"}""",
                """{"s":"\uDC00"}""",
                """{"s":"\uD800x"}""",
                """{"s":"\uD800\uD800"}""",
                """{"s":"\uD800\u0041"}""",
                """{"\uD800":1}""",
                "{\"s\":\"\uD800\"}",
                "{\"s\":\"\uDC00\"}",
                """{"s":"\u+041"}""",
                """{"s":"\u-001"}""",
                """{"s":"\u12"}""",
                """{"s":"\u004G"}""",
                """{"s":"\x"}""",
                "{\"s\":\"line1\nline2\"}",
                "{\"s\":\"a\\n\tb\"}",
                "{\"s\":\"\u0000\"}",
                "{\"s\":\"\\u0041\u0001\"}",
            )
        for (bad in badStrings) {
            val error = assertParseFails(bad)
            assertEquals("Expected SYNTAX for $bad", JsonParseErrorKind.SYNTAX, error.kind)
        }
    }

    @Test
    fun rejectsTrailingContentAndNonJsonWhitespace() {
        val trailingObj = assertParseFails("""{"id":1} extra""")
        assertEquals(JsonParseErrorKind.TRAILING_CONTENT, trailingObj.kind)

        val trailingArr = assertParseFails("""[1,2] x""")
        assertEquals(JsonParseErrorKind.TRAILING_CONTENT, trailingArr.kind)

        val nonJsonWs = assertParseFails("{\"id\":\u000C1}")
        assertEquals(JsonParseErrorKind.SYNTAX, nonJsonWs.kind)

        // Standard RFC 8259 whitespace around values is accepted.
        assertEquals(JsonValue.JsonBoolean(true), JsonParser.parse(" \t\r\n true \r\n\t "))
    }

    @Test
    fun parseOrNullReturnsNullOnAnyErrorAndValueOnSuccess() {
        assertEquals(JsonValue.JsonNumber("42"), JsonParser.parseOrNull("42"))
        assertNull(JsonParser.parseOrNull(""))
        assertNull(JsonParser.parseOrNull("{bad"))
        assertNull(JsonParser.parseOrNull("""{"a":1,"a":2}"""))
        assertNull(JsonParser.parseOrNull("""{"a":1} trailing"""))
        assertNull(JsonParser.parseOrNull("[".repeat(65)))
    }

    private fun assertParseFails(
        input: String,
        maxDepth: Int = JsonParser.DEFAULT_MAX_DEPTH,
    ): JsonParseException {
        try {
            JsonParser.parse(input, maxDepth = maxDepth)
            fail("Expected JsonParseException for: $input")
            error("unreachable")
        } catch (expected: JsonParseException) {
            return expected
        }
    }
}
