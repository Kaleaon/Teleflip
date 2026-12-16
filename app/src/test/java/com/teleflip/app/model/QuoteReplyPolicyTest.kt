package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteReplyPolicyTest {
    @Test
    fun extractChunks_splitsSentencesWithExactUtf16Offsets() {
        val text = "First sentence. Second question? Third shout! Final note"

        val chunks = QuoteReplyPolicy.extractChunks(text)

        assertEquals(
            listOf(
                QuoteChunk("First sentence.", 0),
                QuoteChunk("Second question?", 16),
                QuoteChunk("Third shout!", 33),
                QuoteChunk("Final note", 46),
            ),
            chunks,
        )
        chunks.forEach { chunk ->
            assertEquals(chunk.text, text.substring(chunk.position, chunk.position + chunk.text.length))
        }
    }

    @Test
    fun extractChunks_splitsLinesAndSkipsBlankLines() {
        val text = "  Line one  \n\n\tLine two\r\nLine three. Sentence two!"

        val chunks = QuoteReplyPolicy.extractChunks(text)

        assertEquals(
            listOf(
                QuoteChunk("Line one", 2),
                QuoteChunk("Line two", 15),
                QuoteChunk("Line three.", 25),
                QuoteChunk("Sentence two!", 37),
            ),
            chunks,
        )
        chunks.forEach { chunk ->
            assertEquals(chunk.text, text.substring(chunk.position, chunk.position + chunk.text.length))
        }
    }

    @Test
    fun extractChunks_preservesUtf16OffsetsAcrossSurrogatePairs() {
        val text = "😀 Hello! 🚀 Second sentence."

        val chunks = QuoteReplyPolicy.extractChunks(text)

        assertEquals(2, chunks.size)
        assertEquals(QuoteChunk("😀 Hello!", 0), chunks[0])
        assertEquals(QuoteChunk("🚀 Second sentence.", 10), chunks[1])
        chunks.forEach { chunk ->
            assertEquals(chunk.text, text.substring(chunk.position, chunk.position + chunk.text.length))
        }
    }

    @Test
    fun extractChunks_doesNotSplitUrlsOrDecimals() {
        val text = "Check https://example.com/v1.2 for version 3.14 today. Thanks!"

        val chunks = QuoteReplyPolicy.extractChunks(text)

        assertEquals(
            listOf(
                QuoteChunk("Check https://example.com/v1.2 for version 3.14 today.", 0),
                QuoteChunk("Thanks!", 55),
            ),
            chunks,
        )
    }

    @Test
    fun extractChunks_clampsTo1024CharactersWithoutSplittingSurrogatePair() {
        val prefix = "a".repeat(QuoteReplyPolicy.MAX_QUOTE_LENGTH - 1)
        val overLimit = "$prefix😀tail"

        val chunks = QuoteReplyPolicy.extractChunks(overLimit)

        assertEquals(1, chunks.size)
        assertEquals(0, chunks[0].position)
        assertEquals(QuoteReplyPolicy.MAX_QUOTE_LENGTH - 1, chunks[0].text.length)
        assertFalse(chunks[0].text.last().isHighSurrogate())

        val plainOverLimit = "b".repeat(1500)
        val plainChunks = QuoteReplyPolicy.extractChunks(plainOverLimit)
        assertEquals(1, plainChunks.size)
        assertEquals(QuoteReplyPolicy.MAX_QUOTE_LENGTH, plainChunks[0].text.length)
    }

    @Test
    fun extractChunks_handlesBlankAndSingleChunkInput() {
        assertTrue(QuoteReplyPolicy.extractChunks("").isEmpty())
        assertTrue(QuoteReplyPolicy.extractChunks("   \n\t  ").isEmpty())

        val single = QuoteReplyPolicy.extractChunks("  Only one sentence.  ")
        assertEquals(listOf(QuoteChunk("Only one sentence.", 2)), single)
    }

    @Test
    fun canQuoteMessage_checksTextAndMediaCaption() {
        val textMsg =
            MessageModel(
                id = 1L,
                chatId = 10L,
                senderName = "Alice",
                text = "Hello",
                time = "12:00",
                isOutbound = false,
            )
        val captionedMedia =
            MessageModel(
                id = 2L,
                chatId = 10L,
                senderName = "Alice",
                text = "",
                mediaCaption = "Photo caption",
                mediaType = MediaType.PHOTO,
                time = "12:01",
                isOutbound = false,
            )
        val mediaOnly =
            MessageModel(
                id = 3L,
                chatId = 10L,
                senderName = "Alice",
                text = "",
                mediaCaption = "   ",
                mediaType = MediaType.STICKER,
                time = "12:02",
                isOutbound = false,
            )

        assertTrue(QuoteReplyPolicy.canQuoteMessage(textMsg))
        assertEquals("Hello", QuoteReplyPolicy.extractSourceText(textMsg))
        assertTrue(QuoteReplyPolicy.canQuoteMessage(captionedMedia))
        assertEquals("Photo caption", QuoteReplyPolicy.extractSourceText(captionedMedia))
        assertFalse(QuoteReplyPolicy.canQuoteMessage(mediaOnly))
    }

    @Test
    fun formatMenuLabel_truncatesLongChunkWithEllipsis() {
        val longChunk = QuoteChunk("x".repeat(100), 0)
        val label = QuoteReplyPolicy.formatMenuLabel(longChunk, maxChars = 20)
        assertEquals(20, label.length)
        assertTrue(label.endsWith("…"))
    }
}
