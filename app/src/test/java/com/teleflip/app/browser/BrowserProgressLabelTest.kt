// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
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
}
