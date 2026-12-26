// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserProgressLabelTest {
    @Test
    fun `a loading page shows its percent`() {
        assertEquals("0%", BrowserProgressLabel.pageLabel(0))
        assertEquals("43%", BrowserProgressLabel.pageLabel(43))
        assertEquals("99%", BrowserProgressLabel.pageLabel(99))
    }

    @Test
    fun `no load and a full load show nothing`() {
        assertEquals("", BrowserProgressLabel.pageLabel(null))
        assertEquals("", BrowserProgressLabel.pageLabel(100))
    }

    @Test
    fun `a progress report outside the range is clamped`() {
        assertEquals("0%", BrowserProgressLabel.pageLabel(-5))
        assertEquals("", BrowserProgressLabel.pageLabel(140))
    }

    @Test
    fun `a running download keeps the label over the page percent`() {
        assertEquals("file.zip 1.2 MB", BrowserProgressLabel.displayText(43, "file.zip 1.2 MB"))
        assertEquals("file.zip 1.2 MB", BrowserProgressLabel.displayText(100, "file.zip 1.2 MB"))
        assertEquals("file.zip 1.2 MB", BrowserProgressLabel.displayText(null, "file.zip 1.2 MB"))
    }

    @Test
    fun `the page percent returns when no download is running`() {
        assertEquals("43%", BrowserProgressLabel.displayText(43, null))
        assertEquals("43%", BrowserProgressLabel.displayText(43, ""))
        assertEquals("43%", BrowserProgressLabel.displayText(43, "  "))
    }

    @Test
    fun `neither progress shows nothing`() {
        assertEquals("", BrowserProgressLabel.displayText(null, null))
        assertEquals("", BrowserProgressLabel.displayText(100, null))
    }

    @Test
    fun `page progress announces only once when crossing 50 percent`() {
        assertFalse(BrowserProgressLabel.shouldAnnouncePageProgress(0, midpointAnnounced = false, downloadActive = false))
        assertFalse(BrowserProgressLabel.shouldAnnouncePageProgress(49, midpointAnnounced = false, downloadActive = false))
        assertTrue(BrowserProgressLabel.shouldAnnouncePageProgress(50, midpointAnnounced = false, downloadActive = false))
        assertTrue(BrowserProgressLabel.shouldAnnouncePageProgress(75, midpointAnnounced = false, downloadActive = false))
        assertFalse(BrowserProgressLabel.shouldAnnouncePageProgress(50, midpointAnnounced = true, downloadActive = false))
        assertFalse(BrowserProgressLabel.shouldAnnouncePageProgress(100, midpointAnnounced = false, downloadActive = false))
        assertFalse(BrowserProgressLabel.shouldAnnouncePageProgress(140, midpointAnnounced = false, downloadActive = false))
    }

    @Test
    fun `active download suppresses page progress and load ended announcements`() {
        assertFalse(BrowserProgressLabel.shouldAnnouncePageProgress(50, midpointAnnounced = false, downloadActive = true))
        assertFalse(BrowserProgressLabel.shouldAnnouncePageLoadEnded(wasPageLoading = true, downloadActive = true))
        assertFalse(BrowserProgressLabel.shouldAnnouncePageLoadEnded(wasPageLoading = false, downloadActive = false))
        assertTrue(BrowserProgressLabel.shouldAnnouncePageLoadEnded(wasPageLoading = true, downloadActive = false))
    }

    @Test
    fun `download progress announces on start and then throttles by interval`() {
        assertFalse(
            BrowserProgressLabel.shouldAnnounceDownloadProgress(
                label = "  ",
                lastAnnouncedLabel = null,
                lastAnnouncedAtMs = null,
                nowMs = 1_000L,
            ),
        )
        assertTrue(
            BrowserProgressLabel.shouldAnnounceDownloadProgress(
                label = "Downloading a.zip — 10%",
                lastAnnouncedLabel = null,
                lastAnnouncedAtMs = null,
                nowMs = 1_000L,
            ),
        )
        assertFalse(
            BrowserProgressLabel.shouldAnnounceDownloadProgress(
                label = "Downloading a.zip — 20%",
                lastAnnouncedLabel = "Downloading a.zip — 10%",
                lastAnnouncedAtMs = 1_000L,
                nowMs = 3_999L,
            ),
        )
        assertTrue(
            BrowserProgressLabel.shouldAnnounceDownloadProgress(
                label = "Downloading a.zip — 30%",
                lastAnnouncedLabel = "Downloading a.zip — 10%",
                lastAnnouncedAtMs = 1_000L,
                nowMs = 4_000L,
            ),
        )
        assertFalse(
            BrowserProgressLabel.shouldAnnounceDownloadProgress(
                label = "Downloading a.zip — 30%",
                lastAnnouncedLabel = "Downloading a.zip — 30%",
                lastAnnouncedAtMs = 4_000L,
                nowMs = 10_000L,
            ),
        )
    }
}
