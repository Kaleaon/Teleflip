// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerPackPolicyTest {
    @Test
    fun parsePackLink_parsesHttpsHttpSchemelessAndWwwAddStickers() {
        val expected = StickerPackPolicy.PackLink(slug = "Retro_Cats_01", isCustomEmoji = false)
        assertEquals(expected, StickerPackPolicy.parsePackLink("https://t.me/addstickers/Retro_Cats_01"))
        assertEquals(expected, StickerPackPolicy.parsePackLink("http://t.me/addstickers/Retro_Cats_01"))
        assertEquals(expected, StickerPackPolicy.parsePackLink("t.me/addstickers/Retro_Cats_01"))
        assertEquals(expected, StickerPackPolicy.parsePackLink("https://www.telegram.me/addstickers/Retro_Cats_01/"))
        assertEquals(expected, StickerPackPolicy.parsePackLink("https://t.me/addstickers/Retro_Cats_01?ref=1#top"))
    }

    @Test
    fun parsePackLink_parsesAddEmojiAndTgSchemeLinks() {
        assertEquals(
            StickerPackPolicy.PackLink(slug = "Custom_Faces", isCustomEmoji = true),
            StickerPackPolicy.parsePackLink("https://t.me/addemoji/Custom_Faces"),
        )
        assertEquals(
            StickerPackPolicy.PackLink(slug = "RetroCats", isCustomEmoji = false),
            StickerPackPolicy.parsePackLink("tg://addstickers?set=RetroCats"),
        )
        assertEquals(
            StickerPackPolicy.PackLink(slug = "FancyEmoji", isCustomEmoji = true),
            StickerPackPolicy.parsePackLink("tg://addemoji?foo=bar&set=FancyEmoji"),
        )
    }

    @Test
    fun parsePackLink_rejectsNonPackOrMalformedLinks() {
        assertNull(StickerPackPolicy.parsePackLink(null))
        assertNull(StickerPackPolicy.parsePackLink(""))
        assertNull(StickerPackPolicy.parsePackLink("https://t.me/telegram"))
        assertNull(StickerPackPolicy.parsePackLink("https://t.me/addstickers/"))
        assertNull(StickerPackPolicy.parsePackLink("https://t.me/addstickers/bad-slug!"))
        assertNull(StickerPackPolicy.parsePackLink("https://t.me/addstickers/a/b"))
        assertNull(StickerPackPolicy.parsePackLink("tg://addstickers"))
        assertNull(StickerPackPolicy.parsePackLink("tg://addstickers?set="))
        assertNull(StickerPackPolicy.parsePackLink("tg://resolve?domain=telegram"))
        assertNull(StickerPackPolicy.parsePackLink("https://example.com/addstickers/Cats"))
    }

    @Test
    fun isPackRoute_identifiesMalformedPackRoutesWithoutMatchingOtherUrls() {
        assertTrue(StickerPackPolicy.isPackRoute("https://t.me/addstickers/"))
        assertTrue(StickerPackPolicy.isPackRoute("t.me/addemoji/bad!slug"))
        assertTrue(StickerPackPolicy.isPackRoute("tg://addstickers"))
        assertTrue(StickerPackPolicy.isPackRoute("tg://addemoji?set="))
        assertFalse(StickerPackPolicy.isPackRoute("https://t.me/telegram"))
        assertFalse(StickerPackPolicy.isPackRoute("tg://resolve?domain=telegram"))
        assertFalse(StickerPackPolicy.isPackRoute("https://example.com/addstickers/Cats"))
    }

    @Test
    fun headerMetaAndStatusLabels_formatCountsAndErrors() {
        assertEquals("Sticker Pack • 24 stickers", StickerPackPolicy.headerMeta(isCustomEmoji = false, isMask = false, count = 24))
        assertEquals("Sticker Pack • 1 sticker", StickerPackPolicy.headerMeta(isCustomEmoji = false, isMask = false, count = 1))
        assertEquals("Custom Emoji • 12 emojis", StickerPackPolicy.headerMeta(isCustomEmoji = true, isMask = false, count = 12))
        assertEquals("Custom Emoji • 1 emoji", StickerPackPolicy.headerMeta(isCustomEmoji = true, isMask = false, count = 1))
        assertEquals("Mask Pack • 3 stickers", StickerPackPolicy.headerMeta(isCustomEmoji = false, isMask = true, count = 3))
        assertEquals("Installed", StickerPackPolicy.installStatusLabel(true))
        assertEquals("Not installed", StickerPackPolicy.installStatusLabel(false))
        assertEquals("Sticker pack not found or was deleted", StickerPackPolicy.formatError("STICKERSET_INVALID"))
        assertEquals("Could not load sticker pack", StickerPackPolicy.formatError("UNKNOWN_STICKER_CODE"))
        assertEquals("Could not load sticker pack", StickerPackPolicy.formatError(null))
    }
}
