// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserNavMenuTest {
    @Test
    fun `the first page offers only reload`() {
        assertEquals(
            listOf(BrowserNavMenu.Entry.RELOAD),
            BrowserNavMenu.entries(canGoBack = false, canGoForward = false),
        )
    }

    @Test
    fun `back exists only with a page behind`() {
        assertEquals(
            listOf(BrowserNavMenu.Entry.BACK, BrowserNavMenu.Entry.RELOAD),
            BrowserNavMenu.entries(canGoBack = true, canGoForward = false),
        )
    }

    @Test
    fun `forward exists only with a page ahead`() {
        assertEquals(
            listOf(BrowserNavMenu.Entry.FORWARD, BrowserNavMenu.Entry.RELOAD),
            BrowserNavMenu.entries(canGoBack = false, canGoForward = true),
        )
    }

    @Test
    fun `a page in the middle offers all three in order`() {
        assertEquals(
            listOf(
                BrowserNavMenu.Entry.BACK,
                BrowserNavMenu.Entry.FORWARD,
                BrowserNavMenu.Entry.RELOAD,
            ),
            BrowserNavMenu.entries(canGoBack = true, canGoForward = true),
        )
    }

    @Test
    fun `back and forward name their destination page`() {
        assertEquals(
            "◀ Back: Channel list",
            BrowserNavMenu.label(BrowserNavMenu.Entry.BACK, "Channel list", "https://example.com/list"),
        )
        assertEquals(
            "▶ Forward: Release notes",
            BrowserNavMenu.label(BrowserNavMenu.Entry.FORWARD, "Release notes", "https://example.com/notes"),
        )
    }

    @Test
    fun `a destination title is flattened and capped for a small screen`() {
        assertEquals(
            "◀ Back: Two lines here",
            BrowserNavMenu.label(BrowserNavMenu.Entry.BACK, "  Two\nlines\t here  ", null),
        )
        val longTitle = "A".repeat(80)
        assertEquals(
            "◀ Back: " + "A".repeat(40),
            BrowserNavMenu.label(BrowserNavMenu.Entry.BACK, longTitle, null),
        )
    }

    @Test
    fun `a page with no title is named by its site`() {
        assertEquals(
            "◀ Back: example.com",
            BrowserNavMenu.label(BrowserNavMenu.Entry.BACK, "  ", "https://User@Example.COM:8443/path?q=1"),
        )
        assertEquals(
            "▶ Forward: news.example.org",
            BrowserNavMenu.label(BrowserNavMenu.Entry.FORWARD, null, "http://news.example.org/a#top"),
        )
    }

    @Test
    fun `an unnameable destination keeps the plain label`() {
        assertEquals("◀ Back", BrowserNavMenu.label(BrowserNavMenu.Entry.BACK, null, null))
        assertEquals("◀ Back", BrowserNavMenu.label(BrowserNavMenu.Entry.BACK, "", "about:blank"))
        assertEquals("▶ Forward", BrowserNavMenu.label(BrowserNavMenu.Entry.FORWARD, null, "https://localhost/page"))
        assertEquals("▶ Forward", BrowserNavMenu.label(BrowserNavMenu.Entry.FORWARD, null, "file:///sdcard/page.html"))
    }

    @Test
    fun `reload never names a destination`() {
        assertEquals(
            "↻ Reload",
            BrowserNavMenu.label(BrowserNavMenu.Entry.RELOAD, "Channel list", "https://example.com/list"),
        )
    }
}
