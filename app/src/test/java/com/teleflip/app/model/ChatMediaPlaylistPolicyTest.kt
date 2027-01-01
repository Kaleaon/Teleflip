// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMediaPlaylistPolicyTest {
    private fun msg(
        id: Long,
        mediaType: MediaType = MediaType.PHOTO,
        mediaAlbumId: Long = 0L,
        mediaMimeType: String = "",
        mediaFilePath: String? = "/tmp/f_$id.jpg",
        text: String = "",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 100L,
            senderName = "Alice",
            text = text,
            time = "12:00",
            isOutbound = false,
            mediaType = mediaType,
            mediaFilePath = mediaFilePath,
            mediaFileId = id.toInt(),
            mediaMimeType = mediaMimeType,
            secondaryMetadata =
                if (mediaAlbumId != 0L) {
                    MessageSecondaryMetadata(mediaAlbumId = mediaAlbumId)
                } else {
                    null
                },
        )

    @Test
    fun buildOrdersChronologicallyAndKeepsAlbumItemsContiguous() {
        val album1 = msg(id = 20L, mediaAlbumId = 999L)
        val album2 = msg(id = 21L, mediaAlbumId = 999L)
        val album3 = msg(id = 22L, mediaAlbumId = 999L)
        val earlier = msg(id = 10L, mediaType = MediaType.VIDEO)
        val later = msg(id = 30L, mediaType = MediaType.ANIMATION)
        val imageDoc = msg(id = 35L, mediaType = MediaType.DOCUMENT, mediaMimeType = "image/png", text = "pic.png")
        val videoDoc = msg(id = 40L, mediaType = MediaType.DOCUMENT, mediaMimeType = "video/mp4", text = "clip.mp4")

        // Pass out of order to verify chronological sorting.
        val loaded = listOf(later, album3, earlier, videoDoc, album1, imageDoc, album2)
        val result = ChatMediaPlaylistPolicy.build(loaded, target = album2)

        assertEquals(listOf(10L, 20L, 21L, 22L, 30L, 35L, 40L), result.items.map { it.id })
        assertEquals(2, result.initialIndex)
    }

    @Test
    fun buildExcludesViewOnceExpiredLockedPaidSpoilersStickersAndNonViewableDocs() {
        val photo1 = msg(id = 1L, mediaType = MediaType.PHOTO)
        val viewOnce = msg(id = 2L, mediaType = MediaType.PHOTO).copy(isViewOnce = true)
        val expired = msg(id = 3L, mediaType = MediaType.VIDEO).copy(isExpiredMedia = true)
        val lockedPaid = msg(id = 4L, mediaType = MediaType.PAID_MEDIA).copy(isPaidMediaLocked = true)
        val unlockedPaid = msg(id = 5L, mediaType = MediaType.PAID_MEDIA).copy(isPaidMediaLocked = false)
        val unrevealedSpoiler = msg(id = 6L, mediaType = MediaType.PHOTO).copy(hasSpoiler = true)
        val revealedSpoiler = msg(id = 7L, mediaType = MediaType.VIDEO).copy(hasSpoiler = true)
        val sticker = msg(id = 8L, mediaType = MediaType.STICKER)
        val pdfDoc = msg(id = 9L, mediaType = MediaType.DOCUMENT, mediaMimeType = "application/pdf", mediaFilePath = null, text = "doc.pdf")
        val textOnly = msg(id = 10L, mediaType = MediaType.NONE, text = "Hello")
        val photo2 = msg(id = 11L, mediaType = MediaType.PHOTO)

        val loaded =
            listOf(
                photo1,
                viewOnce,
                expired,
                lockedPaid,
                unlockedPaid,
                unrevealedSpoiler,
                revealedSpoiler,
                sticker,
                pdfDoc,
                textOnly,
                photo2,
            )
        val result =
            ChatMediaPlaylistPolicy.build(
                messages = loaded,
                target = photo1,
                isSpoilerRevealed = { it == 7L },
            )

        assertEquals(listOf(1L, 7L, 11L), result.items.map { it.id })
        assertEquals(0, result.initialIndex)
        assertFalse(ChatMediaPlaylistPolicy.isEligible(viewOnce))
        assertFalse(ChatMediaPlaylistPolicy.isEligible(expired))
        assertFalse(ChatMediaPlaylistPolicy.isEligible(lockedPaid))
        assertFalse(ChatMediaPlaylistPolicy.isEligible(unrevealedSpoiler))
        assertTrue(ChatMediaPlaylistPolicy.isEligible(revealedSpoiler) { it == 7L })
    }

    @Test
    fun buildReturnsEmptyPlaylistForSingleEligibleItemOrIneligibleTarget() {
        val photo = msg(id = 1L, mediaType = MediaType.PHOTO)
        val sticker = msg(id = 2L, mediaType = MediaType.STICKER)

        assertTrue(ChatMediaPlaylistPolicy.build(listOf(photo), target = photo).items.isEmpty())
        assertTrue(ChatMediaPlaylistPolicy.build(listOf(photo, sticker), target = sticker).items.isEmpty())
    }

    @Test
    fun buildPrefersCallerTargetSnapshotForFreshFilePath() {
        val stale = msg(id = 2L, mediaFilePath = null)
        val fresh = stale.copy(mediaFilePath = "/tmp/downloaded_2.jpg")
        val other = msg(id = 1L)

        val result = ChatMediaPlaylistPolicy.build(listOf(other, stale), target = fresh)

        assertEquals(2, result.items.size)
        assertEquals(1, result.initialIndex)
        assertEquals("/tmp/downloaded_2.jpg", result.items[1].mediaFilePath)
    }
}
