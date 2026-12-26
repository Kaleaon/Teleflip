// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [BrowserErrorPage] (standards gap WEB-01):
 * the page carries the title, detail, address and retry hint, and a
 * hostile address can never smuggle markup into it.
 */
class BrowserErrorPageTest {
    @Test
    fun testErrorPageShowsWhileBrowserIsThere() {
        assertTrue(BrowserErrorPage.shouldShow(activityGone = false))
    }

    @Test
    fun testErrorPageNeverShowsAfterLeavingBrowser() {
        assertFalse(BrowserErrorPage.shouldShow(activityGone = true))
    }

    @Test
    fun testPageCarriesTitleDetailUrlAndHint() {
        val html =
            BrowserErrorPage.htmlFor(
                "https://example.com/missing",
                "Page did not load",
                "Check the address and try again.",
                "Press Center to try again.",
            )
        assertTrue(html.contains("Page did not load"))
        assertTrue(html.contains("Check the address and try again."))
        assertTrue(html.contains("https://example.com/missing"))
        assertTrue(html.contains("Press Center to try again."))
    }

    @Test
    fun testPageHasViewportMetaAndNoScript() {
        val html =
            BrowserErrorPage.htmlFor(
                "https://example.com/",
                "Title",
                "Detail.",
                "Hint.",
            )
        assertTrue(html.contains("width=device-width"))
        assertFalse(html.contains("<script"))
    }

    @Test
    fun testUrlMarkupIsEscaped() {
        val html =
            BrowserErrorPage.htmlFor(
                "https://example.com/?q=<script>alert(1)</script>",
                "Title",
                "Detail.",
                "Hint.",
            )
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertFalse(html.contains("<script>alert(1)</script>"))
    }

    @Test
    fun testTitleAndDetailMarkupIsEscaped() {
        val html =
            BrowserErrorPage.htmlFor(
                "https://example.com/",
                "A <b>bold</b> title",
                "Detail with \"quotes\" & <tags>.",
                "Hint.",
            )
        assertFalse(html.contains("<b>bold</b>"))
        assertTrue(html.contains("A &lt;b&gt;bold&lt;/b&gt; title"))
        assertTrue(html.contains("&quot;quotes&quot; &amp; &lt;tags&gt;."))
    }

    @Test
    fun testEscapeHtmlCoversFiveCharacters() {
        assertEquals(
            "&amp;&lt;&gt;&quot;&#39;",
            BrowserErrorPage.escapeHtml("&<>\"'"),
        )
    }

    @Test
    fun testEscapeHtmlLeavesPlainTextAlone() {
        assertEquals("plain text 123", BrowserErrorPage.escapeHtml("plain text 123"))
    }

    @Test
    fun testPageEmitsLangTitleMainLandmarkAndAlertRole() {
        val html =
            BrowserErrorPage.htmlFor(
                "https://example.com/missing",
                "Page did not load",
                "Check the address and try again.",
                "Press Center to try again.",
                lang = "en-US",
            )
        assertTrue(html.contains("<html lang=\"en-US\">"))
        assertTrue(html.contains("<title>Page did not load</title>"))
        assertTrue(html.contains("<main role=\"main\">"))
        assertTrue(html.contains("</main>"))
        assertTrue(
            html.contains(
                """
                <div role="alert">
                <h1>Page did not load</h1>
                <p>Check the address and try again.</p>
                </div>
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun testTitleTagEscapesMarkup() {
        val html =
            BrowserErrorPage.htmlFor(
                "https://example.com/",
                "A <script>Title</script>",
                "Detail.",
                "Hint.",
                lang = "en",
            )
        assertTrue(html.contains("<title>A &lt;script&gt;Title&lt;/script&gt;</title>"))
    }

    @Test
    fun testLangAttributeIsEscaped() {
        val html =
            BrowserErrorPage.htmlFor(
                "https://example.com/",
                "Title",
                "Detail.",
                "Hint.",
                lang = "en\" onclick=\"alert(1)",
            )
        assertTrue(html.contains("<html lang=\"en&quot; onclick=&quot;alert(1)\">"))
        assertFalse(html.contains("onclick=\"alert(1)\""))
    }

    @Test
    fun testBlankOrUndeterminedLangFallsBackToEnglish() {
        for (rawLang in listOf("", "   ", "und", "UND")) {
            val html =
                BrowserErrorPage.htmlFor(
                    "https://example.com/",
                    "Title",
                    "Detail.",
                    "Hint.",
                    lang = rawLang,
                )
            assertTrue("Expected fallback lang=\"en\" for '$rawLang'", html.contains("<html lang=\"en\">"))
        }
    }
}
