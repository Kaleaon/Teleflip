package com.teleflip.app.browser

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

    private fun block(
        url: String,
        pageUrl: String? = "https://example.com/",
    ): Boolean = BrowserAdBlock.shouldBlock(url, pageUrl, enabled = true, isForMainFrame = false)
}
