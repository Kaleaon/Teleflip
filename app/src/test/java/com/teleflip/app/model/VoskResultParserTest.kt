package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class VoskResultParserTest {
    @Test
    fun finalResultTextIsExtracted() {
        assertEquals("hello world", VoskResultParser.parseFinalResult("""{"text": "hello world"}"""))
        assertEquals(
            "the time is 3:30",
            VoskResultParser.parseFinalResult("""{ "result" : [], "text" : "the time is 3:30" }"""),
        )
    }

    @Test
    fun emptyPartialAndMalformedReadAsNothingHeard() {
        assertEquals("", VoskResultParser.parseFinalResult("""{"text": ""}"""))
        assertEquals("", VoskResultParser.parseFinalResult("""{"partial": "hel"}"""))
        assertEquals("", VoskResultParser.parseFinalResult(""))
        assertEquals("", VoskResultParser.parseFinalResult("not json"))
        assertEquals("", VoskResultParser.parseFinalResult("""{"text": 42}"""))
        assertEquals("", VoskResultParser.parseFinalResult("""{"text": "unterminated}"""))
    }

    @Test
    fun escapesAreDecoded() {
        assertEquals(
            "say \"hi\" \\ done",
            VoskResultParser.parseFinalResult("""{"text": "say \"hi\" \\ done"}"""),
        )
        assertEquals("café", VoskResultParser.parseFinalResult("""{"text": "caf\u00e9"}"""))
    }

    @Test
    fun segmentsJoinWithSingleSpaces() {
        assertEquals("one two three", VoskResultParser.joinSegments(listOf("one", "", " two ", "three")))
        assertEquals("", VoskResultParser.joinSegments(emptyList()))
        assertEquals("", VoskResultParser.joinSegments(listOf("", "  ")))
    }
}
