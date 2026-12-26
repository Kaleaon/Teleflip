package com.teleflip.app.browser

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageEntitiesTest {
    private fun message(
        text: String = "",
        mediaCaption: String = "",
        mediaType: MediaType = MediaType.NONE,
        formatting: List<MessageFormatting> = emptyList(),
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
}
