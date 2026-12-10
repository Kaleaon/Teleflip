package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSearchPolicyTest {
    @Test
    fun queryIsTrimmedSingleSpacedAndCapped() {
        assertEquals("funny cat", MediaSearchPolicy.normalizeQuery("  funny   cat  "))
        assertEquals("", MediaSearchPolicy.normalizeQuery("   "))
        assertEquals(
            MediaSearchPolicy.MAX_QUERY_CHARS,
            MediaSearchPolicy.normalizeQuery("x".repeat(200)).length,
        )
        assertTrue(MediaSearchPolicy.isSearchable(" cat "))
        assertFalse(MediaSearchPolicy.isSearchable("  "))
    }

    @Test
    fun packTitleAndEmptyTextNameTheQuery() {
        assertEquals("🔎 GIFs: cat", MediaSearchPolicy.packTitle(isGif = true, query = " cat "))
        assertEquals(
            "🔎 Stickers: cat",
            MediaSearchPolicy.packTitle(isGif = false, query = "cat"),
        )
        assertEquals(
            "No GIFs found for \"cat\"",
            MediaSearchPolicy.emptyText(isGif = true, query = "cat"),
        )
        assertEquals(
            "No stickers found for \"cat\"",
            MediaSearchPolicy.emptyText(isGif = false, query = "cat"),
        )
    }

    @Test
    fun inlineGifResultsSendByResultIdNotFileId() {
        assertEquals(
            MediaSearchPolicy.GifSendRoute.INLINE_RESULT,
            MediaSearchPolicy.gifSendRoute(queryId = 7L, resultId = "r1", fileId = 42, filePath = "/tmp/a.gif"),
        )
        assertEquals(
            MediaSearchPolicy.GifSendRoute.SAVED_ANIMATION,
            MediaSearchPolicy.gifSendRoute(queryId = 0L, resultId = "", fileId = 42, filePath = null),
        )
        assertEquals(
            MediaSearchPolicy.GifSendRoute.DOCUMENT,
            MediaSearchPolicy.gifSendRoute(queryId = 0L, resultId = "", fileId = 0, filePath = "/tmp/a.gif"),
        )
        assertEquals(
            MediaSearchPolicy.GifSendRoute.TEXT,
            MediaSearchPolicy.gifSendRoute(queryId = 7L, resultId = "", fileId = 0, filePath = null),
        )
    }
}
