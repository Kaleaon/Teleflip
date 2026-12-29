// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BioLinkExtractorTest {
    @Test
    fun testReturnsEmptyForBlankOrPlainTextBio() {
        assertEquals(emptyList<String>(), BioLinkExtractor.extract(null))
        assertEquals(emptyList<String>(), BioLinkExtractor.extract(""))
        assertEquals(emptyList<String>(), BioLinkExtractor.extract("Flip phone enthusiast & coffee drinker."))
    }

    @Test
    fun testExtractsHttpHttpsTelegramAndWwwLinksInOrder() {
        val bio = "Site: https://example.com/blog. Channel: t.me/teleflip_news and www.example.org/docs!"
        assertEquals(
            listOf(
                "https://example.com/blog",
                "t.me/teleflip_news",
                "https://www.example.org/docs",
            ),
            BioLinkExtractor.extract(bio),
        )
    }

    @Test
    fun testPreservesBalancedParenthesesAndDeduplicates() {
        val bio =
            "Read (https://en.wikipedia.org/wiki/Cat_(disambiguation)) and https://en.wikipedia.org/wiki/Cat_(disambiguation)"
        assertEquals(
            listOf("https://en.wikipedia.org/wiki/Cat_(disambiguation)"),
            BioLinkExtractor.extract(bio),
        )
    }

    @Test
    fun testExtractsTgSchemeAndIgnoresBlockedSchemes() {
        val bio = "Join tg://resolve?domain=teleflip — ignore file:///etc/passwd javascript:alert(1) data:text/html,x intent://foo"
        assertEquals(
            listOf("tg://resolve?domain=teleflip"),
            BioLinkExtractor.extract(bio),
        )
    }
}
