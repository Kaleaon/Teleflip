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
}
