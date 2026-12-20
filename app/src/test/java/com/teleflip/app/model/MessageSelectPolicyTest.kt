package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSelectPolicyTest {
    @Test
    fun rowTitle_includesCheckmarkSenderAndTimestamp() {
        val inbound =
            MessageModel(
                id = 1L,
                chatId = 10L,
                senderName = "Alex",
                text = "Flight tickets are booked",
                time = "14:18",
                isOutbound = false,
            )
        assertEquals("✓ Alex · 14:18", MessageSelectPolicy.rowTitle(inbound, isSelected = true))
        assertEquals("○ Alex · 14:18", MessageSelectPolicy.rowTitle(inbound, isSelected = false))

        val outboundNoName =
            MessageModel(
                id = 2L,
                chatId = 10L,
                senderName = "",
                text = "I will bring copies",
                time = "14:21",
                isOutbound = true,
            )
        assertEquals("○ You · 14:21", MessageSelectPolicy.rowTitle(outboundNoName, isSelected = false))
    }

    @Test
    fun rowSubtitle_formatsTextCaptionAndMediaFallback() {
        val textMsg =
            MessageModel(
                id = 1L,
                chatId = 10L,
                senderName = "Alex",
                text = "Flight tickets\n  are booked for Friday",
                time = "14:18",
                isOutbound = false,
            )
        assertEquals("Flight tickets are booked for Friday", MessageSelectPolicy.rowSubtitle(textMsg))

        val captionedPhoto =
            MessageModel(
                id = 2L,
                chatId = 10L,
                senderName = "Alex",
                text = "",
                mediaType = MediaType.PHOTO,
                mediaCaption = "Boarding pass confirmation",
                time = "14:20",
                isOutbound = false,
            )
        assertEquals("📷 Photo: Boarding pass confirmation", MessageSelectPolicy.rowSubtitle(captionedPhoto))

        val bareVoice =
            MessageModel(
                id = 3L,
                chatId = 10L,
                senderName = "Maya",
                text = "",
                mediaType = MediaType.VOICE,
                time = "14:22",
                isOutbound = false,
            )
        assertEquals("🎤 Voice", MessageSelectPolicy.rowSubtitle(bareVoice))
    }

    @Test
    fun filterForwardable_excludesViewOnceAndExpiredMedia() {
        val normal = MessageModel(id = 1L, chatId = 10L, senderName = "Alex", text = "Hi", time = "14:00", isOutbound = false)
        val viewOnce = normal.copy(id = 2L, isViewOnce = true)
        val expired = normal.copy(id = 3L, isExpiredMedia = true)

        val result = MessageSelectPolicy.filterForwardable(listOf(normal, viewOnce, expired))
        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test
    fun hasAnyCaption_checksNonBlankMediaCaptions() {
        val plain = MessageModel(id = 1L, chatId = 10L, senderName = "Alex", text = "Hello", time = "14:00", isOutbound = false)
        val captioned = plain.copy(id = 2L, text = "", mediaType = MediaType.PHOTO, mediaCaption = "Receipt")

        assertFalse(MessageSelectPolicy.hasAnyCaption(listOf(plain)))
        assertTrue(MessageSelectPolicy.hasAnyCaption(listOf(plain, captioned)))
    }

    @Test
    fun formatBatchCopyText_ordersChronologicallyAndPrefixesMultipleSenders() {
        val first = MessageModel(id = 10L, chatId = 1L, senderName = "Alex", text = "First message", time = "14:18", isOutbound = false)
        val second =
            MessageModel(
                id = 20L,
                chatId = 1L,
                senderName = "Maya",
                text = "",
                mediaType = MediaType.PHOTO,
                mediaCaption = "Caption note",
                time = "14:19",
                isOutbound = false,
            )
        val thirdBlank = MessageModel(id = 30L, chatId = 1L, senderName = "Sam", text = "", mediaType = MediaType.STICKER, time = "14:20", isOutbound = false)

        // Pass out of order to verify chronological sorting by id
        val multiSender = MessageSelectPolicy.formatBatchCopyText(listOf(thirdBlank, second, first))
        assertEquals("Alex: First message\nMaya: Caption note", multiSender)

        val sameSenderSecond = first.copy(id = 25L, text = "Follow-up note")
        val singleSender = MessageSelectPolicy.formatBatchCopyText(listOf(sameSenderSecond, first))
        assertEquals("First message\nFollow-up note", singleSender)
    }
}
