// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSharePolicyTest {
    private fun baseMsg(
        id: Long = 1L,
        sender: String = "Alex",
        text: String = "",
        mediaType: MediaType = MediaType.NONE,
        mediaCaption: String = "",
        mediaFileId: Int = 0,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 10L,
            senderName = sender,
            text = text,
            time = "12:00",
            isOutbound = false,
            mediaType = mediaType,
            mediaCaption = mediaCaption,
            mediaFileId = mediaFileId,
        )

    @Test
    fun canShare_allowsTextMediaDocumentVoiceLocationAndUnlockedPaidMedia() {
        assertTrue(MessageSharePolicy.canShare(baseMsg(text = "Hello world")))
        assertFalse(MessageSharePolicy.canShare(baseMsg(text = "   ")))

        assertTrue(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.PHOTO, mediaFileId = 10)))
        assertTrue(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.VIDEO).copy(mediaFilePath = "/tmp/a.mp4")))
        assertTrue(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.VOICE, mediaFileId = 12)))
        assertTrue(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.AUDIO, mediaFileId = 13)))
        assertTrue(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.DOCUMENT, mediaFileId = 14)))
        assertTrue(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.ANIMATION, mediaFileId = 15)))
        assertTrue(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.STICKER, mediaFileId = 16)))
        assertTrue(
            MessageSharePolicy.canShare(
                baseMsg(mediaType = MediaType.PAID_MEDIA, mediaFileId = 17).copy(isPaidMediaLocked = false),
            ),
        )
        assertTrue(
            MessageSharePolicy.canShare(
                baseMsg(mediaType = MediaType.LOCATION).copy(
                    secondaryMetadata = MessageSecondaryMetadata(latitude = 37.7749, longitude = -122.4194),
                ),
            ),
        )
    }

    @Test
    fun canShare_blocksProtectedViewOnceExpiredLockedPaidAndNonShareableTypes() {
        assertFalse(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.PHOTO, mediaFileId = 1).copy(isViewOnce = true)))
        assertFalse(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.VIDEO, mediaFileId = 2).copy(isExpiredMedia = true)))
        assertFalse(
            MessageSharePolicy.canShare(
                baseMsg(mediaType = MediaType.PAID_MEDIA, mediaFileId = 3).copy(isPaidMediaLocked = true),
            ),
        )
        assertFalse(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.INVOICE, text = "Invoice")))
        assertFalse(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.PAYMENT_RECEIPT, text = "Receipt")))
        assertFalse(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.PREMIUM_GIFT_CODE, text = "Gift")))
        assertFalse(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.STAR_GIFT, text = "Star Gift")))
        assertFalse(MessageSharePolicy.canShare(baseMsg(mediaType = MediaType.POLL, text = "Poll")))
    }

    @Test
    fun resolveMimeType_usesDeclaredExtensionAndMediaTypeFallbacks() {
        assertEquals("application/pdf", MessageSharePolicy.resolveMimeType(MediaType.DOCUMENT, "application/pdf", "/tmp/report.bin"))
        assertEquals("image/jpeg", MessageSharePolicy.resolveMimeType(MediaType.PHOTO, "", "/tmp/sunset.JPG"))
        assertEquals(
            "application/vnd.android.package-archive",
            MessageSharePolicy.resolveMimeType(MediaType.DOCUMENT, "application/octet-stream", "/tmp/app.apk"),
        )
        assertEquals("audio/ogg", MessageSharePolicy.resolveMimeType(MediaType.VOICE, "", null))
        assertEquals("video/*", MessageSharePolicy.resolveMimeType(MediaType.VIDEO, "", null))
        assertEquals("image/webp", MessageSharePolicy.resolveMimeType(MediaType.STICKER, "", null))
        assertEquals("text/plain", MessageSharePolicy.resolveMimeType(MediaType.LOCATION, "", null))
        assertEquals(
            "application/octet-stream",
            MessageSharePolicy.resolveMimeType(MediaType.DOCUMENT, "application/octet-stream", "/tmp/file.unknownext"),
        )
    }

    @Test
    fun resolveBatchMimeType_reducesToCommonTypeOrWildcard() {
        assertEquals("*/*", MessageSharePolicy.resolveBatchMimeType(emptyList()))
        assertEquals("image/jpeg", MessageSharePolicy.resolveBatchMimeType(listOf("image/jpeg", "image/jpeg")))
        assertEquals("image/*", MessageSharePolicy.resolveBatchMimeType(listOf("image/jpeg", "image/png")))
        assertEquals("*/*", MessageSharePolicy.resolveBatchMimeType(listOf("image/jpeg", "application/pdf")))
    }

    @Test
    fun formatShareText_andFormatBatchText_formatCaptionsLocationsAndMultipleSenders() {
        val locWithVenue =
            baseMsg(id = 5L, sender = "Alex", mediaType = MediaType.LOCATION).copy(
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        latitude = 37.7749,
                        longitude = -122.4194,
                        venueTitle = "Trailhead",
                        venueAddress = "San Francisco, CA",
                    ),
            )
        assertEquals(
            "Trailhead — San Francisco, CA\nhttps://maps.google.com/?q=37.774900,-122.419400",
            MessageSharePolicy.formatShareText(locWithVenue),
        )

        val plainLoc =
            baseMsg(id = 6L, mediaType = MediaType.LOCATION).copy(
                secondaryMetadata = MessageSecondaryMetadata(latitude = 51.5, longitude = -0.12),
            )
        assertEquals("https://maps.google.com/?q=51.500000,-0.120000", MessageSharePolicy.formatShareText(plainLoc))

        val first = baseMsg(id = 10L, sender = "Alex", text = "Hello")
        val second = baseMsg(id = 20L, sender = "Maya", mediaType = MediaType.PHOTO, mediaCaption = "Sunset ridge", mediaFileId = 9)
        val viewOnce = baseMsg(id = 15L, sender = "Sam", text = "Secret").copy(isViewOnce = true)

        assertEquals(
            "Alex: Hello\nMaya: Sunset ridge",
            MessageSharePolicy.formatBatchText(listOf(second, viewOnce, first)),
        )
        assertEquals(
            "Hello\nFollow-up",
            MessageSharePolicy.formatBatchText(listOf(first, first.copy(id = 12L, text = "Follow-up"))),
        )
    }

    @Test
    fun filterBatchForShare_omitsProtectedAndUnshareableItemsWithCounts() {
        val textMsg = baseMsg(id = 1L, text = "Notes")
        val photoMsg = baseMsg(id = 2L, mediaType = MediaType.PHOTO, mediaFileId = 101)
        val viewOnce = baseMsg(id = 3L, mediaType = MediaType.PHOTO, mediaFileId = 102).copy(isViewOnce = true)
        val expired = baseMsg(id = 4L, mediaType = MediaType.VIDEO, mediaFileId = 103).copy(isExpiredMedia = true)
        val lockedPaid = baseMsg(id = 5L, mediaType = MediaType.PAID_MEDIA, mediaFileId = 104).copy(isPaidMediaLocked = true)
        val invoice = baseMsg(id = 6L, mediaType = MediaType.INVOICE, text = "Pay")

        val result = MessageSharePolicy.filterBatchForShare(listOf(textMsg, photoMsg, viewOnce, expired, lockedPaid, invoice))
        assertEquals(listOf(1L, 2L), result.eligible.map { it.id })
        assertEquals(3, result.protectedCount)
        assertEquals(1, result.unshareableCount)
    }
}
