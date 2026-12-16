// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPrintPageTest {
    @Test
    fun `title names the job`() {
        assertEquals("Example News", BrowserPrintPage.jobName("Example News", "https://example.com/a"))
    }

    @Test
    fun `blank title falls back to host`() {
        assertEquals("example.com", BrowserPrintPage.jobName("  ", "https://example.com/a"))
        assertEquals("example.com", BrowserPrintPage.jobName(null, "http://user@example.com:8080/a"))
    }

    @Test
    fun `non web pages cannot be printed`() {
        assertNull(BrowserPrintPage.jobName("x", "about:blank"))
        assertNull(BrowserPrintPage.jobName("x", "file:///sdcard/a.html"))
        assertNull(BrowserPrintPage.jobName("x", null))
        assertNull(BrowserPrintPage.jobName("x", "https://localhost/a"))
        assertNull(BrowserPrintPage.jobName("x", "https://exa mple.com/a"))
    }

    @Test
    fun `hostile title is sanitized and capped`() {
        val name = BrowserPrintPage.jobName("../../etc/passwd", "https://example.com/")
        assertEquals("etc passwd", name)
        val long = BrowserPrintPage.jobName("a".repeat(200), "https://example.com/")
        assertTrue(long!!.length <= BrowserPrintPage.MAX_NAME_LENGTH)
    }

    @Test
    fun `whitespace collapses`() {
        assertEquals("a b", BrowserPrintPage.jobName(" a\n\t b ", "https://example.com/"))
    }
}
