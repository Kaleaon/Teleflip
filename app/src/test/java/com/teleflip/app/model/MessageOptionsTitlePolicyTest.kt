package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageOptionsTitlePolicyTest {
    @Test
    fun senderAndSnippetNameTheMessage() {
        assertEquals(
            "Alice: see you at six",
            MessageOptionsTitlePolicy.title("Alice", "see you at six", ""),
        )
    }

    @Test
    fun captionIsTheSnippetWhenTextIsBlank() {
        assertEquals(
            "Bob: beach day",
            MessageOptionsTitlePolicy.title("Bob", "", "beach day"),
        )
    }

    @Test
    fun whitespaceCollapsesToOneLine() {
        assertEquals(
            "Alice: line one line two",
            MessageOptionsTitlePolicy.title("Alice", "line one\n  line two", ""),
        )
    }

    @Test
    fun longTitlesTruncateWithEllipsis() {
        val title =
            MessageOptionsTitlePolicy.title(
                "Alice",
                "this is a very long message that keeps going and going",
                "",
            )
        assertTrue(title.length <= 48)
        assertTrue(title.endsWith("…"))
    }

    @Test
    fun unknownMessageFallsBack() {
        assertEquals(
            "Message Actions",
            MessageOptionsTitlePolicy.title("", "", ""),
        )
        assertEquals(
            "Alice",
            MessageOptionsTitlePolicy.title("Alice", "", ""),
        )
    }
}
