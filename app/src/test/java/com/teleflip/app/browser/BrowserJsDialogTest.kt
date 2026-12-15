// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserJsDialogTest {
    @Test
    fun `message is trimmed`() {
        assertEquals("Delete this?", BrowserJsDialog.messageText("  Delete this?  "))
    }

    @Test
    fun `blank message is empty for plain wording`() {
        assertEquals("", BrowserJsDialog.messageText(null))
        assertEquals("", BrowserJsDialog.messageText("   "))
    }

    @Test
    fun `long message is capped with an ellipsis`() {
        val shown = BrowserJsDialog.messageText("x".repeat(600))
        assertEquals(BrowserJsDialog.MAX_MESSAGE_LENGTH + 1, shown.length)
        assertTrue(shown.endsWith("…"))
    }

    @Test
    fun `message at the cap is shown whole`() {
        val message = "x".repeat(BrowserJsDialog.MAX_MESSAGE_LENGTH)
        assertEquals(message, BrowserJsDialog.messageText(message))
    }

    @Test
    fun `prompt default is kept and capped`() {
        assertEquals("Joe", BrowserJsDialog.defaultText("Joe"))
        assertEquals("", BrowserJsDialog.defaultText(null))
        assertEquals(
            BrowserJsDialog.MAX_DEFAULT_LENGTH,
            BrowserJsDialog.defaultText("y".repeat(600)).length,
        )
    }

    @Test
    fun `leave page wording keeps the page's own message`() {
        assertEquals("Your draft is unsaved.", BrowserJsDialog.leavePageText("  Your draft is unsaved.  "))
    }

    @Test
    fun `generic leave warning is dropped for plain wording`() {
        assertEquals("", BrowserJsDialog.leavePageText("Changes you made may not be saved."))
        assertEquals("", BrowserJsDialog.leavePageText("Are you sure you want to leave this page?"))
        assertEquals("", BrowserJsDialog.leavePageText(null))
        assertEquals("", BrowserJsDialog.leavePageText("   "))
    }

    @Test
    fun `site label is the host without scheme or path`() {
        assertEquals("example.com", BrowserJsDialog.siteLabel("https://example.com/page?x=1"))
        assertEquals("example.com", BrowserJsDialog.siteLabel("http://example.com"))
    }

    @Test
    fun `unusable address names no site`() {
        assertEquals("This site", BrowserJsDialog.siteLabel(null))
        assertEquals("This site", BrowserJsDialog.siteLabel("  "))
        assertEquals("This site", BrowserJsDialog.siteLabel("https:///page"))
    }
}
