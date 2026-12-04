// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chat-cache size options (Joe-reported 1.0.7 bug (b), Dec 3 2026,
 * step 3): the Settings control offers nine sizes from 100 MB to
 * 100 GB, default 2 GB, and a stored cap that is not exactly an
 * offered size maps to the largest offered size that fits inside
 * it, so the Settings checkmark always lands on a real choice.
 */
class ChatCacheSizeOptionsTest {
    @Test
    fun allOptionsWithinBandAndOrdered() {
        val options = ChatCacheSizeOptions.ALL
        assertEquals(9, options.size)
        assertEquals(ChatCacheLimits.MIN_MAX_BYTES, options.first().bytes)
        assertEquals(ChatCacheLimits.MAX_MAX_BYTES, options.last().bytes)
        assertTrue(options.contains(ChatCacheSizeOptions.Option(ChatCacheLimits.DEFAULT_MAX_BYTES, "2 GB")))
        for (i in 1 until options.size) {
            assertTrue(options[i].bytes > options[i - 1].bytes)
        }
    }

    @Test
    fun formatBytesWholeUnits() {
        assertEquals("0 B", ChatCacheSizeOptions.formatBytes(0L))
        assertEquals("512 B", ChatCacheSizeOptions.formatBytes(512L))
        assertEquals("1 KB", ChatCacheSizeOptions.formatBytes(1536L))
        assertEquals("100 MB", ChatCacheSizeOptions.formatBytes(100L * ChatCacheSizeOptions.MB))
        assertEquals("312 MB", ChatCacheSizeOptions.formatBytes(312L * ChatCacheSizeOptions.MB + 500_000L))
        assertEquals("2 GB", ChatCacheSizeOptions.formatBytes(2L * ChatCacheSizeOptions.GB))
        assertEquals("100 GB", ChatCacheSizeOptions.formatBytes(100L * ChatCacheSizeOptions.GB))
    }

    @Test
    fun optionForExactMatch() {
        assertEquals("2 GB", ChatCacheSizeOptions.optionFor(2L * ChatCacheSizeOptions.GB).label)
        assertEquals("100 MB", ChatCacheSizeOptions.optionFor(100L * ChatCacheSizeOptions.MB).label)
        assertEquals("100 GB", ChatCacheSizeOptions.optionFor(100L * ChatCacheSizeOptions.GB).label)
    }

    @Test
    fun optionForBetweenSizesFallsToLargestThatFits() {
        assertEquals("2 GB", ChatCacheSizeOptions.optionFor(3L * ChatCacheSizeOptions.GB).label)
        assertEquals("500 MB", ChatCacheSizeOptions.optionFor(750L * ChatCacheSizeOptions.MB).label)
    }

    @Test
    fun optionForOutsideBandClampsToEnds() {
        assertEquals("100 MB", ChatCacheSizeOptions.optionFor(50L * ChatCacheSizeOptions.MB).label)
        assertEquals("100 GB", ChatCacheSizeOptions.optionFor(200L * ChatCacheSizeOptions.GB).label)
    }

    @Test
    fun labelForDefaultCap() {
        assertEquals("2 GB", ChatCacheSizeOptions.labelFor(ChatCacheLimits.DEFAULT_MAX_BYTES))
    }
}
