// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedMediaPolicyTest {
    @Test
    fun categoriesCoverSharedMediaKinds() {
        assertEquals(
            listOf("PHOTOS", "VIDEOS", "GIFS", "FILES", "LINKS", "VOICE", "AUDIO"),
            SharedMediaPolicy.Category.values().map { it.name },
        )
    }

    @Test
    fun titleShowsTotalOnlyWhenKnown() {
        assertEquals("🖼️ Photos (12)", SharedMediaPolicy.title(SharedMediaPolicy.Category.PHOTOS, 12))
        assertEquals("🖼️ Photos", SharedMediaPolicy.title(SharedMediaPolicy.Category.PHOTOS, 0))
        assertEquals("🖼️ Photos", SharedMediaPolicy.title(SharedMediaPolicy.Category.PHOTOS, -1))
    }

    @Test
    fun rowLabelCapsDetailAndAddsMeta() {
        val item = SharedMediaPolicy.Item(7L, "x".repeat(80), "Joe", "2026-12-10")
        val label = SharedMediaPolicy.rowLabel(item)
        assertTrue(label.startsWith("x".repeat(47) + "…"))
        assertTrue(label.endsWith("\n   Joe · 2026-12-10"))
        assertEquals(
            "Photo",
            SharedMediaPolicy.rowLabel(SharedMediaPolicy.Item(1L, "Photo", "", "")),
        )
        assertEquals(
            "Message",
            SharedMediaPolicy.rowLabel(SharedMediaPolicy.Item(1L, "  ", "", "")),
        )
    }

    @Test
    fun hasMoreNeedsNextPageAndUnloadedRows() {
        assertTrue(SharedMediaPolicy.hasMore(100, 30, 55L))
        assertTrue(SharedMediaPolicy.hasMore(0, 30, 55L))
        assertFalse(SharedMediaPolicy.hasMore(30, 30, 55L))
        assertFalse(SharedMediaPolicy.hasMore(100, 30, 0L))
        assertFalse(SharedMediaPolicy.hasMore(100, 0, 55L))
    }

    @Test
    fun mergePageDropsDuplicates() {
        val existing =
            listOf(
                SharedMediaPolicy.Item(3L, "c", "", ""),
                SharedMediaPolicy.Item(2L, "b", "", ""),
            )
        val page =
            SharedMediaPolicy.Page(
                totalCount = 4,
                items =
                    listOf(
                        SharedMediaPolicy.Item(2L, "b again", "", ""),
                        SharedMediaPolicy.Item(1L, "a", "", ""),
                    ),
                nextFromMessageId = 0L,
            )
        assertEquals(listOf(3L, 2L, 1L), SharedMediaPolicy.mergePage(existing, page).map { it.messageId })
    }

    @Test
    fun durationAndSizeLabels() {
        assertEquals("", SharedMediaPolicy.durationLabel(0))
        assertEquals("0:07", SharedMediaPolicy.durationLabel(7))
        assertEquals("12:05", SharedMediaPolicy.durationLabel(725))
        assertEquals("", SharedMediaPolicy.sizeLabel(0))
        assertEquals("512 B", SharedMediaPolicy.sizeLabel(512))
        assertEquals("3 KB", SharedMediaPolicy.sizeLabel(3072))
        assertEquals("1.5 MB", SharedMediaPolicy.sizeLabel(1572864))
    }

    @Test
    fun opensInViewerOnlyForPhotosVideosAndGifs() {
        assertTrue(SharedMediaPolicy.opensInViewer(SharedMediaPolicy.Category.PHOTOS))
        assertTrue(SharedMediaPolicy.opensInViewer(SharedMediaPolicy.Category.VIDEOS))
        assertTrue(SharedMediaPolicy.opensInViewer(SharedMediaPolicy.Category.GIFS))
        assertFalse(SharedMediaPolicy.opensInViewer(SharedMediaPolicy.Category.FILES))
        assertFalse(SharedMediaPolicy.opensInViewer(SharedMediaPolicy.Category.LINKS))
        assertFalse(SharedMediaPolicy.opensInViewer(SharedMediaPolicy.Category.VOICE))
        assertFalse(SharedMediaPolicy.opensInViewer(SharedMediaPolicy.Category.AUDIO))
    }

    @Test
    fun buildViewerPlaylistPreservesOrderAndExcludesIneligibleItems() {
        fun photoModel(
            id: Long,
            hasSpoiler: Boolean = false,
            isViewOnce: Boolean = false,
        ) = MessageModel(
            id = id,
            chatId = 100L,
            senderName = "Joe",
            text = "",
            time = "12:00",
            isOutbound = false,
            mediaType = MediaType.PHOTO,
            hasSpoiler = hasSpoiler,
            isViewOnce = isViewOnce,
        )

        val items =
            listOf(
                SharedMediaPolicy.Item(30L, "Newest", "Joe", "2026-12-10", viewerMessage = photoModel(30L)),
                SharedMediaPolicy.Item(25L, "Spoiler", "Joe", "2026-12-10", viewerMessage = photoModel(25L, hasSpoiler = true)),
                SharedMediaPolicy.Item(20L, "Middle", "Joe", "2026-12-10", viewerMessage = photoModel(20L)),
                SharedMediaPolicy.Item(15L, "ViewOnce", "Joe", "2026-12-10", viewerMessage = photoModel(15L, isViewOnce = true)),
                SharedMediaPolicy.Item(10L, "Oldest", "Joe", "2026-12-10", viewerMessage = photoModel(10L)),
            )

        val built = SharedMediaPolicy.buildViewerPlaylist(items, selectedMessageId = 20L)
        assertEquals(listOf(30L, 20L, 10L), built?.items?.map { it.id })
        assertEquals(1, built?.initialIndex)
        assertEquals(null, SharedMediaPolicy.buildViewerPlaylist(items, selectedMessageId = 25L))
    }
}
