package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAdBlockTest {
    @Test
    fun testKnownAdHostsAndSubdomainsBlocked() {
        assertTrue(block("https://doubleclick.net/ad.js"))
        assertTrue(block("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(block("https://www.google-analytics.com/analytics.js"))
    }

    @Test
    fun testOrdinaryHostsLoad() {
        assertFalse(block("https://example.com/app.js"))
        assertFalse(block("https://notdoubleclick.net.evil.example/ad.js"))
        assertFalse(block("not a url"))
    }

    @Test
    fun testMainFrameAndDisabledNeverBlock() {
        assertFalse(
            BrowserAdBlock.shouldBlock(
                "https://doubleclick.net/",
                pageUrl = null,
                enabled = true,
                isForMainFrame = true,
            ),
        )
        assertFalse(
            BrowserAdBlock.shouldBlock(
                "https://doubleclick.net/ad.js",
                pageUrl = "https://example.com/",
                enabled = false,
                isForMainFrame = false,
            ),
        )
    }

    @Test
    fun testSameSiteAssetsLoad() {
        assertFalse(block("https://stats.doubleclick.net/x.js", pageUrl = "https://doubleclick.net/home"))
        assertTrue(block("https://doubleclick.net/ad.js", pageUrl = "https://example.com/news"))
    }

    @Test
    fun testShouldBlockHostMatchesShouldBlockAcrossEdgeCases() {
        val cases =
            listOf(
                Triple("https://DOUBLECLICK.NET/ad.js", "https://example.com/", true),
                Triple("https://WWW.DOUBLECLICK.NET/ad.js", "https://example.com/", true),
                Triple("https://Sub.PageAd2.GoogleSyndication.COM/a.js", "https://example.com/", true),
                Triple("https://www.www.doubleclick.net/ad.js", "https://example.com/", true),
                Triple("https://notdoubleclick.net/ad.js", "https://example.com/", false),
                Triple("https://doubleclick.net.example.com/ad.js", "https://example.com/", false),
                Triple("https://stats.doubleclick.net/x.js", "https://WWW.DOUBLECLICK.NET/home", false),
                Triple("https://WWW.DOUBLECLICK.NET/x.js", "https://stats.doubleclick.net/home", false),
                Triple("https://DOUBLECLICK.NET/x.js", "https://doubleclick.net/home", false),
                Triple("https://doubleclick.net/ad.js", null, true),
                Triple("https://doubleclick.net/ad.js", "https://www./", true),
                Triple("https://www./ad.js", "https://example.com/", false),
            )
        for ((url, pageUrl, expected) in cases) {
            val fromUrl = BrowserAdBlock.shouldBlock(url, pageUrl, enabled = true, isForMainFrame = false)
            val fromHost =
                BrowserAdBlock.shouldBlockHost(
                    host = BrowserAdBlock.hostOf(url),
                    pageHost = pageUrl?.let(BrowserAdBlock::hostOf),
                    enabled = true,
                    isForMainFrame = false,
                )
            assertEquals("shouldBlock mismatch for $url on $pageUrl", expected, fromUrl)
            assertEquals("shouldBlockHost mismatch for $url on $pageUrl", fromUrl, fromHost)
        }
    }

    @Test
    fun testShouldBlockHostHandlesNullEmptyAndMalformedInputs() {
        assertFalse(BrowserAdBlock.shouldBlockHost(null, "example.com", enabled = true, isForMainFrame = false))
        assertFalse(BrowserAdBlock.shouldBlockHost("", "example.com", enabled = true, isForMainFrame = false))
        assertFalse(BrowserAdBlock.shouldBlockHost("www.", "example.com", enabled = true, isForMainFrame = false))
        assertFalse(BrowserAdBlock.shouldBlockHost("doubleclick.net", "example.com", enabled = false, isForMainFrame = false))
        assertFalse(BrowserAdBlock.shouldBlockHost("doubleclick.net", "example.com", enabled = true, isForMainFrame = true))
        assertTrue(BrowserAdBlock.shouldBlockHost("doubleclick.net", "", enabled = true, isForMainFrame = false))
        assertTrue(BrowserAdBlock.shouldBlock("https://doubleclick.net/ad.js", "not a url", enabled = true, isForMainFrame = false))
        assertFalse(BrowserAdBlock.shouldBlock("data:text/html,hi", "https://example.com/", enabled = true, isForMainFrame = false))
        assertFalse(BrowserAdBlock.shouldBlock("about:blank", "https://example.com/", enabled = true, isForMainFrame = false))
    }

    @Test
    fun testHundredNonBlockedHostsPassQuickly() {
        val hosts = Array(100) { index -> "cdn$index.static.example.org" }
        for (i in hosts.indices) {
            assertFalse(BrowserAdBlock.shouldBlockHost(hosts[i], "www.example.org", enabled = true, isForMainFrame = false))
        }
    }

    private fun block(
        url: String,
        pageUrl: String? = "https://example.com/",
    ): Boolean = BrowserAdBlock.shouldBlock(url, pageUrl, enabled = true, isForMainFrame = false)
}
