package com.teleflip.app.browser

import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageEntitiesTest {
    private fun message(
        text: String = "",
        mediaCaption: String = "",
        mediaType: MediaType = MediaType.NONE,
        formatting: List<MessageFormatting> = emptyList(),
        linkPreview: LinkPreviewSummary? = null,
    ) = MessageModel(
        id = 1L,
        chatId = 2L,
        senderName = "Alex",
        text = text,
        time = "10:42",
        isOutbound = false,
        mediaType = mediaType,
        mediaCaption = mediaCaption,
        formatting = formatting,
        linkPreview = linkPreview,
    )

    @Test
    fun testExtractsAllSupportedEntityKindsInMessageOrder() {
        val body = "Ping @alex about #weekend deploy, run /status, call +1 555-0148, email ops@teleflip.app or https://teleflip.app"
        val result =
            MessageEntities.extract(
                message(
                    text = body,
                    formatting =
                        listOf(
                            MessageFormatting(0, 4, "bold"),
                            MessageFormatting(body.indexOf("@alex"), 5, "mention"),
                            MessageFormatting(body.indexOf("#weekend"), 8, "hashtag"),
                            MessageFormatting(body.indexOf("/status"), 7, "botcommand"),
                            MessageFormatting(body.indexOf("+1 555-0148"), 11, "phone"),
                            MessageFormatting(body.indexOf("ops@teleflip.app"), 16, "email"),
                            MessageFormatting(body.indexOf("https://teleflip.app"), 20, "url", "https://teleflip.app"),
                        ),
                ),
            )

        assertEquals(
            listOf(
                MessageEntity(MessageEntityKind.MENTION, "@alex", "@alex"),
                MessageEntity(MessageEntityKind.HASHTAG, "#weekend", "#weekend"),
                MessageEntity(MessageEntityKind.BOT_COMMAND, "/status", "/status"),
                MessageEntity(MessageEntityKind.PHONE, "+1 555-0148", "+1 555-0148"),
                MessageEntity(MessageEntityKind.EMAIL, "ops@teleflip.app", "ops@teleflip.app"),
                MessageEntity(MessageEntityKind.URL, "https://teleflip.app", "https://teleflip.app"),
            ),
            result,
        )
    }

    @Test
    fun testPreservesMentionNameUserId() {
        val body = "Ask Alex Chen about this"
        val result =
            MessageEntities.extract(
                message(
                    text = body,
                    formatting = listOf(MessageFormatting(4, 9, "mention", userId = 42L)),
                ),
            )

        assertEquals(
            listOf(MessageEntity(MessageEntityKind.MENTION, "Alex Chen", "Alex Chen", userId = 42L)),
            result,
        )
    }

    @Test
    fun testSlicesFromMediaCaptionForCaptionedMedia() {
        val caption = "See #release with @ops"
        val result =
            MessageEntities.extract(
                message(
                    text = "[Photo]",
                    mediaCaption = caption,
                    mediaType = MediaType.PHOTO,
                    formatting =
                        listOf(
                            MessageFormatting(4, 8, "hashtag"),
                            MessageFormatting(18, 4, "mention"),
                        ),
                ),
            )

        assertEquals(
            listOf(
                MessageEntity(MessageEntityKind.HASHTAG, "#release", "#release"),
                MessageEntity(MessageEntityKind.MENTION, "@ops", "@ops"),
            ),
            result,
        )
    }

    @Test
    fun testDeduplicatesRepeatedEntitiesCaseInsensitivelyInOrder() {
        val body = "@Alex #Team @alex #team https://example.com https://example.com"
        val result =
            MessageEntities.extract(
                message(
                    text = body,
                    formatting =
                        listOf(
                            MessageFormatting(0, 5, "mention"),
                            MessageFormatting(6, 5, "hashtag"),
                            MessageFormatting(12, 5, "mention"),
                            MessageFormatting(18, 5, "hashtag"),
                            MessageFormatting(24, 19, "url", "https://example.com"),
                            MessageFormatting(44, 19, "url", "https://example.com"),
                        ),
                ),
            )

        assertEquals(
            listOf(
                MessageEntity(MessageEntityKind.MENTION, "@Alex", "@Alex"),
                MessageEntity(MessageEntityKind.HASHTAG, "#Team", "#Team"),
                MessageEntity(MessageEntityKind.URL, "https://example.com", "https://example.com"),
            ),
            result,
        )
    }

    @Test
    fun testSkipsBlankOutOfBoundsAndUnsupportedEntities() {
        val body = "Hi #ok"
        val result =
            MessageEntities.extract(
                message(
                    text = body,
                    formatting =
                        listOf(
                            MessageFormatting(0, 2, "spoiler"),
                            MessageFormatting(0, 4, "url", ""),
                            MessageFormatting(50, 5, "hashtag"),
                            MessageFormatting(3, 3, "hashtag"),
                        ),
                ),
            )

        assertEquals(listOf(MessageEntity(MessageEntityKind.HASHTAG, "#ok", "#ok")), result)
    }

    @Test
    fun testExtractsCodeEntitiesPreservingExactValueAndCollapsingDisplayText() {
        val multilineCode = "  val x = 1\n  val y = 2\n"
        val longCode = "a".repeat(90)
        val body = "Code 482910\n$multilineCode\n   \n$longCode"
        val result =
            MessageEntities.extract(
                message(
                    text = body,
                    formatting =
                        listOf(
                            MessageFormatting(body.indexOf("482910"), 6, "code"),
                            MessageFormatting(body.indexOf(multilineCode), multilineCode.length, "code"),
                            MessageFormatting(body.indexOf("\n   \n"), 5, "code"),
                            MessageFormatting(body.indexOf(longCode), longCode.length, "code"),
                        ),
                ),
            )

        assertEquals(3, result.size)
        assertEquals(MessageEntity(MessageEntityKind.CODE, "482910", "482910"), result[0])
        assertEquals(MessageEntity(MessageEntityKind.CODE, "val x = 1 val y = 2", multilineCode), result[1])
        assertEquals(MessageEntityKind.CODE, result[2].kind)
        assertEquals(longCode, result[2].value)
        assertEquals(72, result[2].displayText.length)
        assertEquals("${"a".repeat(71)}…", result[2].displayText)
    }

    @Test
    fun testDeduplicatesCodeEntitiesCaseSensitively() {
        val body = "Codes: Abc123 abc123 Abc123"
        val result =
            MessageEntities.extract(
                message(
                    text = body,
                    formatting =
                        listOf(
                            MessageFormatting(7, 6, "code"),
                            MessageFormatting(14, 6, "code"),
                            MessageFormatting(21, 6, "code"),
                        ),
                ),
            )

        assertEquals(
            listOf(
                MessageEntity(MessageEntityKind.CODE, "Abc123", "Abc123"),
                MessageEntity(MessageEntityKind.CODE, "abc123", "abc123"),
            ),
            result,
        )
    }

    @Test
    fun testExtractsPreviewOnlyUrlAndReportsHasUrl() {
        val msg =
            message(
                text = "Check this out",
                linkPreview = LinkPreviewSummary(url = "  https://teleflip.app/release  ", title = "Release Notes"),
            )

        assertTrue(MessageEntities.hasUrl(msg))
        assertEquals(
            listOf(MessageEntity(MessageEntityKind.URL, "https://teleflip.app/release", "https://teleflip.app/release")),
            MessageEntities.extract(msg),
        )
    }

    @Test
    fun testSkipsNullAndBlankLinkPreviewUrls() {
        val noPreview = message(text = "Plain text")
        val blankPreview =
            message(
                text = "Preview without url",
                linkPreview = LinkPreviewSummary(url = "   ", title = "Untitled"),
            )
        val blankFormattingUrl =
            message(
                text = "Broken url entity",
                formatting = listOf(MessageFormatting(0, 6, "url", "   ")),
            )

        assertFalse(MessageEntities.hasUrl(noPreview))
        assertFalse(MessageEntities.hasUrl(blankPreview))
        assertFalse(MessageEntities.hasUrl(blankFormattingUrl))
        assertEquals(emptyList<MessageEntity>(), MessageEntities.extract(noPreview))
        assertEquals(emptyList<MessageEntity>(), MessageEntities.extract(blankPreview))
    }

    @Test
    fun testDeduplicatesExactAndNormalizedPreviewUrlsAgainstFormatting() {
        val exactMatch =
            message(
                text = "https://example.com",
                formatting = listOf(MessageFormatting(0, 19, "url", "https://example.com")),
                linkPreview = LinkPreviewSummary(url = "https://example.com"),
            )
        val normalizedMatch =
            message(
                text = "Visit example.com",
                formatting = listOf(MessageFormatting(6, 11, "url", "example.com")),
                linkPreview = LinkPreviewSummary(url = "HTTPS://EXAMPLE.COM/"),
            )
        val httpVsHttpsMatch =
            message(
                text = "http://example.com/",
                formatting = listOf(MessageFormatting(0, 19, "url", "http://example.com/")),
                linkPreview = LinkPreviewSummary(url = "https://example.com"),
            )

        assertEquals(
            listOf(MessageEntity(MessageEntityKind.URL, "https://example.com", "https://example.com")),
            MessageEntities.extract(exactMatch),
        )
        assertEquals(
            listOf(MessageEntity(MessageEntityKind.URL, "example.com", "example.com")),
            MessageEntities.extract(normalizedMatch),
        )
        assertEquals(
            listOf(MessageEntity(MessageEntityKind.URL, "http://example.com/", "http://example.com/")),
            MessageEntities.extract(httpVsHttpsMatch),
        )
    }

    @Test
    fun testAppendsDistinctPreviewUrlAfterFormattingEntities() {
        val msg =
            message(
                text = "See @alex and https://example.com/one",
                formatting =
                    listOf(
                        MessageFormatting(4, 5, "mention"),
                        MessageFormatting(14, 23, "url", "https://example.com/one"),
                    ),
                linkPreview = LinkPreviewSummary(url = "https://example.com/two"),
            )

        assertEquals(
            listOf(
                MessageEntity(MessageEntityKind.MENTION, "@alex", "@alex"),
                MessageEntity(MessageEntityKind.URL, "https://example.com/one", "https://example.com/one"),
                MessageEntity(MessageEntityKind.URL, "https://example.com/two", "https://example.com/two"),
            ),
            MessageEntities.extract(msg),
        )
    }

    @Test
    fun testPreservesCaseSensitiveUrlPathsAndHandlesMalformedUrls() {
        val caseSensitivePaths =
            message(
                text = "Short links https://bit.ly/AbC",
                formatting = listOf(MessageFormatting(12, 18, "url", "https://bit.ly/AbC")),
                linkPreview = LinkPreviewSummary(url = "https://BIT.LY/abc"),
            )
        val malformedUrls =
            message(
                text = "Malformed link",
                formatting = listOf(MessageFormatting(0, 9, "url", "https://example.com/bad path")),
                linkPreview = LinkPreviewSummary(url = "https://example.com/bad path"),
            )

        assertEquals(
            listOf(
                MessageEntity(MessageEntityKind.URL, "https://bit.ly/AbC", "https://bit.ly/AbC"),
                MessageEntity(MessageEntityKind.URL, "https://BIT.LY/abc", "https://BIT.LY/abc"),
            ),
            MessageEntities.extract(caseSensitivePaths),
        )
        assertEquals(
            listOf(MessageEntity(MessageEntityKind.URL, "https://example.com/bad path", "https://example.com/bad path")),
            MessageEntities.extract(malformedUrls),
        )
    }
}
