// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GiftCodePolicyTest {
    @Test
    fun parseGiftCodeLinkAcceptsTmeTelegramMeAndSchemelessForms() {
        assertEquals("abc123_X-9", GiftCodePolicy.parseGiftCodeLink("https://t.me/giftcode/abc123_X-9"))
        assertEquals("abc123", GiftCodePolicy.parseGiftCodeLink("http://t.me/giftcode/abc123"))
        assertEquals("abc123", GiftCodePolicy.parseGiftCodeLink("t.me/giftcode/abc123"))
        assertEquals("abc123", GiftCodePolicy.parseGiftCodeLink("https://www.t.me/giftcode/abc123/"))
        assertEquals("abc123", GiftCodePolicy.parseGiftCodeLink("https://telegram.me/giftcode/abc123?ref=1#top"))
        assertEquals("abc123", GiftCodePolicy.parseGiftCodeLink("telegram.me/giftcode/abc123"))
        assertEquals("abc123", GiftCodePolicy.parseGiftCodeLink("  https://T.ME/GiftCode/abc123  "))
    }

    @Test
    fun parseGiftCodeLinkAcceptsTgSchemeForm() {
        assertEquals("slug_42-A", GiftCodePolicy.parseGiftCodeLink("tg://giftcode?slug=slug_42-A"))
        assertEquals("slug42", GiftCodePolicy.parseGiftCodeLink("TG://GIFTCODE?foo=1&SLUG=slug42#frag"))
    }

    @Test
    fun parseGiftCodeLinkRejectsInvalidAndNonGiftCodeUrls() {
        assertNull(GiftCodePolicy.parseGiftCodeLink(null))
        assertNull(GiftCodePolicy.parseGiftCodeLink(""))
        assertNull(GiftCodePolicy.parseGiftCodeLink("   "))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://t.me/giftcode"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://t.me/giftcode/"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://t.me/giftcode/abc/extra"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://t.me/giftcode/a%20b"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://t.me/giftcode/bad!code"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://t.me/giftcode/has space"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("tg://giftcode"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("tg://giftcode?slug="))
        assertNull(GiftCodePolicy.parseGiftCodeLink("tg://giftcode?slug=bad!code"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("tg://resolve?domain=giftcode"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://example.com/giftcode/abc123"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("ftp://t.me/giftcode/abc123"))
        assertNull(GiftCodePolicy.parseGiftCodeLink("https://t.me/gamebot/play"))
    }

    @Test
    fun isGiftCodeRouteDetectsMalformedGiftCodeUrlsWithoutFalsePositives() {
        assertTrue(GiftCodePolicy.isGiftCodeRoute("https://t.me/giftcode/"))
        assertTrue(GiftCodePolicy.isGiftCodeRoute("t.me/giftcode/bad!code"))
        assertTrue(GiftCodePolicy.isGiftCodeRoute("tg://giftcode"))
        assertTrue(GiftCodePolicy.isGiftCodeRoute("tg://giftcode?slug="))
        assertFalse(GiftCodePolicy.isGiftCodeRoute("https://t.me/gamebot/play"))
        assertFalse(GiftCodePolicy.isGiftCodeRoute("tg://resolve?domain=bot"))
        assertFalse(GiftCodePolicy.isGiftCodeRoute("https://example.com/giftcode/abc"))
    }

    @Test
    fun giftCodeUrlBuildsCanonicalLink() {
        assertEquals("https://t.me/giftcode/XYZ_99", GiftCodePolicy.giftCodeUrl("  XYZ_99  "))
    }

    @Test
    fun previewLinesFormatUnclaimedAndClaimedSummaries() {
        val unclaimed =
            GiftCodePolicy.previewLines(
                GiftCodePolicy.GiftCodeSummary(
                    monthCount = 3,
                    dayCount = 0,
                    isFromGiveaway = true,
                    creatorLabel = "News Channel",
                    useDate = 0,
                ),
            )
        assertTrue(unclaimed.any { it.contains("3 months of Telegram Premium") })
        assertTrue(unclaimed.any { it.contains("Giveaway prize") })
        assertTrue(unclaimed.any { it.contains("News Channel") })
        assertTrue(unclaimed.any { it.contains("Unclaimed") })

        val claimed =
            GiftCodePolicy.previewLines(
                GiftCodePolicy.GiftCodeSummary(
                    monthCount = 1,
                    dayCount = 0,
                    isFromGiveaway = false,
                    creatorLabel = "",
                    useDate = 1_700_000_000,
                ),
            )
        assertTrue(claimed.any { it.contains("1 month of Telegram Premium") })
        assertTrue(claimed.any { it.contains("Direct gift") })
        assertTrue(claimed.any { it.contains("Already claimed (2023-11-14)") })
    }

    @Test
    fun formatErrorMapsKnownTdlibCodesToPlainText() {
        assertTrue(GiftCodePolicy.formatError("GIFT_SLUG_EXPIRED").contains("expired", ignoreCase = true))
        assertTrue(GiftCodePolicy.formatError("GIFT_CODE_ALREADY_USED").contains("already been claimed", ignoreCase = true))
        assertTrue(GiftCodePolicy.formatError("GIFT_CODE_NOT_FOUND").contains("invalid", ignoreCase = true))
        assertTrue(GiftCodePolicy.formatError("GIFT_SLUG_INVALID").contains("invalid", ignoreCase = true))
        assertTrue(GiftCodePolicy.formatError("PREMIUM_CURRENTLY_UNAVAILABLE").contains("unavailable", ignoreCase = true))
        assertEquals("Connection problem. Check your signal and try again.", GiftCodePolicy.formatError("NETWORK_TIMEOUT"))
        assertEquals("Could not process this gift code.", GiftCodePolicy.formatError("CUSTOM_GIFT_CODE_ERR"))
        assertEquals("Could not process this gift code.", GiftCodePolicy.formatError("  "))
    }
}
