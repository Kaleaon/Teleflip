package com.teleflip.app.browser

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageLinksTest {
    private fun message(
        formatting: List<MessageFormatting>,
        mediaType: MediaType = MediaType.NONE,
    ) = MessageModel(
        id = 1L,
        chatId = 2L,
        senderName = "Test",
        text = "see https://example.com",
        time = "21:20",
        isOutbound = false,
        mediaType = mediaType,
        formatting = formatting,
    )

    @Test
    fun testPlainAndTextUrlEntitiesAreExtractedInOrder() {
        val result =
            MessageLinks.extract(
                message(
                    listOf(
                        MessageFormatting(0, 4, "bold"),
                        MessageFormatting(5, 19, "url", "https://example.com"),
                        MessageFormatting(30, 10, "url", "https://other.example/page"),
                    ),
                ),
            )
        assertEquals(listOf("https://example.com", "https://other.example/page"), result)
    }

    @Test
    fun testDuplicateUrlsAreListedOnce() {
        val result =
            MessageLinks.extract(
                message(
                    listOf(
                        MessageFormatting(0, 19, "url", "https://example.com"),
                        MessageFormatting(25, 19, "url", "https://example.com"),
                    ),
                ),
            )
        assertEquals(listOf("https://example.com"), result)
    }

    @Test
    fun testLinkInMediaCaptionFormattingIsExtracted() {
        val result =
            MessageLinks.extract(
                message(
                    listOf(MessageFormatting(0, 19, "url", "https://example.com")),
                    mediaType = MediaType.PHOTO,
                ),
            )
        assertEquals(listOf("https://example.com"), result)
    }

    @Test
    fun testBlankUrlEntitiesAreSkipped() {
        val result =
            MessageLinks.extract(
                message(
                    listOf(
                        MessageFormatting(0, 4, "url", ""),
                        MessageFormatting(5, 19, "url", "https://example.com"),
                    ),
                ),
            )
        assertEquals(listOf("https://example.com"), result)
    }

    @Test
    fun testMessageWithoutLinksExtractsNothing() {
        val result =
            MessageLinks.extract(
                message(listOf(MessageFormatting(0, 4, "bold"))),
            )
        assertEquals(emptyList<String>(), result)
    }
}
