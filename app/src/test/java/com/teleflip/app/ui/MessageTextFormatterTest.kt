package com.teleflip.app.ui

import android.text.Spannable
import android.text.style.QuoteSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessageTextFormatterTest {
    @Test
    fun testFormatCaptionUnderlinesUrlAtCaptionRelativeOffset() {
        val formatted =
            MessageTextFormatter.formatCaption(
                "See example.com for details",
                listOf(MessageFormatting(offset = 4, length = 11, kind = "url", url = "https://example.com")),
            )
        val spans = (formatted as Spannable).getSpans(0, formatted.length, UnderlineSpan::class.java)
        assertEquals(1, spans.size)
        assertEquals(4, formatted.getSpanStart(spans[0]))
        assertEquals(15, formatted.getSpanEnd(spans[0]))
    }

    @Test
    fun testFormatCaptionAppliesBoldSpan() {
        val formatted =
            MessageTextFormatter.formatCaption(
                "Hello world",
                listOf(MessageFormatting(offset = 0, length = 5, kind = "bold")),
            )
        val spans = (formatted as Spannable).getSpans(0, formatted.length, StyleSpan::class.java)
        assertEquals(1, spans.size)
        assertEquals(0, formatted.getSpanStart(spans[0]))
        assertEquals(5, formatted.getSpanEnd(spans[0]))
    }

    @Test
    fun testFormatCaptionIgnoresOutOfRangeEntity() {
        val formatted =
            MessageTextFormatter.formatCaption(
                "Short",
                listOf(MessageFormatting(offset = 10, length = 5, kind = "url", url = "https://example.com")),
            )
        val spans = (formatted as Spannable).getSpans(0, formatted.length, UnderlineSpan::class.java)
        assertEquals(0, spans.size)
        assertEquals("Short", formatted.toString())
    }

    @Test
    fun testFormatCaptionIgnoresNegativeOffsetAndZeroLength() {
        val formatted =
            MessageTextFormatter.formatCaption(
                "Hello",
                listOf(
                    MessageFormatting(offset = -1, length = 3, kind = "bold"),
                    MessageFormatting(offset = 1, length = 0, kind = "italic"),
                ),
            )
        val spans = (formatted as Spannable).getSpans(0, formatted.length, Any::class.java)
        assertEquals(0, spans.size)
    }

    @Test
    fun testFormatCaptionEmptyCaptionReturnsEmpty() {
        val formatted = MessageTextFormatter.formatCaption("", emptyList())
        assertEquals("", formatted.toString())
    }

    @Test
    fun testFormatMediaEarlyReturnUntouched() {
        // Document with a caption that is NOT inside message.text: format()
        // returns the text unformatted — the Phase 2b fix is formatCaption(),
        // not this early return.
        val message =
            MessageModel(
                id = 1L,
                chatId = 1L,
                senderName = "A",
                text = "📄 file.pdf",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.DOCUMENT,
                mediaCaption = "See example.com",
                formatting = listOf(MessageFormatting(offset = 4, length = 11, kind = "url")),
            )
        val formatted = MessageTextFormatter.format(message)
        val spans = (formatted as Spannable).getSpans(0, formatted.length, UnderlineSpan::class.java)
        assertEquals(0, spans.size)
        assertEquals("📄 file.pdf", formatted.toString())
    }

    @Test
    fun testFormatAppliesBoldSpanForMentionEntity() {
        val message =
            MessageModel(
                id = 2L,
                chatId = 10L,
                senderName = "Alice",
                text = "Hey @bob and Charlie",
                time = "12:01",
                isOutbound = false,
                formatting =
                    listOf(
                        MessageFormatting(offset = 4, length = 4, kind = "mention"),
                        MessageFormatting(offset = 13, length = 7, kind = "mention"),
                    ),
            )
        val formatted = MessageTextFormatter.format(message)
        val spans = (formatted as Spannable).getSpans(0, formatted.length, StyleSpan::class.java)
        assertEquals(2, spans.size)
        assertEquals(android.graphics.Typeface.BOLD, spans[0].style)
        assertEquals(4, formatted.getSpanStart(spans[0]))
        assertEquals(8, formatted.getSpanEnd(spans[0]))
        assertEquals(android.graphics.Typeface.BOLD, spans[1].style)
        assertEquals(13, formatted.getSpanStart(spans[1]))
        assertEquals(20, formatted.getSpanEnd(spans[1]))
    }

    @Test
    fun testFormatCaptionAppliesBoldSpanForMentionEntity() {
        val formatted =
            MessageTextFormatter.formatCaption(
                "Photo with Bob Jones",
                listOf(MessageFormatting(offset = 11, length = 9, kind = "mention")),
            )
        val spans = (formatted as Spannable).getSpans(0, formatted.length, StyleSpan::class.java)
        assertEquals(1, spans.size)
        assertEquals(android.graphics.Typeface.BOLD, spans[0].style)
        assertEquals(11, formatted.getSpanStart(spans[0]))
        assertEquals(20, formatted.getSpanEnd(spans[0]))
    }

    @Test
    fun testFormatMemoizesFormattedTextOnMessageModel() {
        val message =
            MessageModel(
                id = 2L,
                chatId = 1L,
                senderName = "Alice",
                text = "Hello bold world",
                time = "12:01",
                isOutbound = false,
                formatting = listOf(MessageFormatting(offset = 6, length = 4, kind = "bold")),
            )
        assertNull(message.formattedText)

        val first = MessageTextFormatter.format(message)
        val second = MessageTextFormatter.format(message)

        assertNotNull(message.formattedText)
        assertSame(first, second)
        assertSame(first, message.formattedText)
        val spans = (second as Spannable).getSpans(0, second.length, StyleSpan::class.java)
        assertEquals(1, spans.size)
    }

    @Test
    fun testFormatRevealSpoilersDoesNotPolluteCachedMaskedText() {
        val message =
            MessageModel(
                id = 3L,
                chatId = 1L,
                senderName = "Alice",
                text = "Secret text",
                time = "12:02",
                isOutbound = false,
                formatting = listOf(MessageFormatting(offset = 0, length = 6, kind = "spoiler")),
            )

        val maskedFirst = MessageTextFormatter.format(message)
        assertEquals("██████ text", maskedFirst.toString())

        val revealed = MessageTextFormatter.format(message, revealSpoilers = true)
        assertEquals("Secret text", revealed.toString())
        assertNotSame(maskedFirst, revealed)

        val maskedSecond = MessageTextFormatter.format(message)
        assertSame(maskedFirst, maskedSecond)
        assertEquals("██████ text", maskedSecond.toString())
    }

    @Test
    fun testFormatCacheInvalidatedOnEditCopyAndExplicitInvalidate() {
        val original =
            MessageModel(
                id = 4L,
                chatId = 1L,
                senderName = "Alice",
                text = "Original bold",
                time = "12:03",
                isOutbound = true,
                formatting = listOf(MessageFormatting(offset = 9, length = 4, kind = "bold")),
            )
        val cachedOriginal = MessageTextFormatter.format(original)
        assertSame(cachedOriginal, original.formattedText)

        val edited =
            original.copy(
                text = "Edited italic",
                formatting = listOf(MessageFormatting(offset = 7, length = 6, kind = "italic")),
                isEdited = true,
            )
        assertNull(edited.formattedText)
        val formattedEdited = MessageTextFormatter.format(edited)
        assertNotSame(cachedOriginal, formattedEdited)
        assertEquals("Edited italic", formattedEdited.toString())

        original.invalidateFormattedText()
        assertNull(original.formattedText)
        assertNull(original.formattedCaption)
        val reformatted = MessageTextFormatter.format(original)
        assertNotSame(cachedOriginal, reformatted)
        assertEquals("Original bold", reformatted.toString())
    }

    @Test
    fun testFormatCaptionMemoizesOnMessageModelAndResetsOnCaptionEdit() {
        val message =
            MessageModel(
                id = 5L,
                chatId = 1L,
                senderName = "Bob",
                text = "📄 [File] See example.com",
                time = "12:04",
                isOutbound = false,
                mediaType = MediaType.DOCUMENT,
                mediaCaption = "See example.com",
                formatting = listOf(MessageFormatting(offset = 4, length = 11, kind = "url", url = "https://example.com")),
            )
        assertNull(message.formattedCaption)

        val first = MessageTextFormatter.formatCaption(message)
        val second = MessageTextFormatter.formatCaption(message)
        assertSame(first, second)
        assertSame(first, message.formattedCaption)

        val edited = message.copy(mediaCaption = "Updated caption", formatting = emptyList(), isEdited = true)
        assertNull(edited.formattedCaption)
        val editedCaption = MessageTextFormatter.formatCaption(edited)
        assertNotSame(first, editedCaption)
        assertEquals("Updated caption", editedCaption.toString())
    }

    @Test
    fun testFormatCaptionBoldsHashtagAndUnderlinesEmail() {
        val formatted =
            MessageTextFormatter.formatCaption(
                "#flip mail a@b.co",
                listOf(
                    MessageFormatting(offset = 0, length = 5, kind = "hashtag"),
                    MessageFormatting(offset = 11, length = 6, kind = "email"),
                ),
            )
        val bold = (formatted as Spannable).getSpans(0, formatted.length, StyleSpan::class.java)
        assertEquals(1, bold.size)
        assertEquals(0, formatted.getSpanStart(bold[0]))
        assertEquals(5, formatted.getSpanEnd(bold[0]))
        val underlined = formatted.getSpans(0, formatted.length, UnderlineSpan::class.java)
        assertEquals(1, underlined.size)
        assertEquals(11, formatted.getSpanStart(underlined[0]))
        assertEquals(17, formatted.getSpanEnd(underlined[0]))
    }

    @Test
    fun testFormatCaptionQuotesBlockquote() {
        val formatted =
            MessageTextFormatter.formatCaption(
                "quoted words",
                listOf(MessageFormatting(offset = 0, length = 12, kind = "blockquote")),
            )
        val quotes = (formatted as Spannable).getSpans(0, formatted.length, QuoteSpan::class.java)
        assertEquals(1, quotes.size)
        assertEquals(0, formatted.getSpanStart(quotes[0]))
        assertEquals(12, formatted.getSpanEnd(quotes[0]))
    }
}
