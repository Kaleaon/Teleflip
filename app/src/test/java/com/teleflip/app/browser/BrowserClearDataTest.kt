package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserClearDataTest {
    @Test
    fun testConfirmTextNamesWhatClearsAndWhatStays() {
        val text = BrowserClearData.confirmText()
        assertTrue(text.startsWith("Clear history"))
        assertTrue(text.contains("cookies (sites will sign you out)"))
        assertTrue(text.contains("page cache"))
        assertTrue(text.contains("site storage"))
        assertTrue(text.contains("saved form entries"))
        assertTrue(text.endsWith("Your bookmarks and browser settings stay."))
    }

    @Test
    fun testBookmarksAndSettingsAreNeverCleared() {
        assertFalse(BrowserClearData.CLEARED.any { it.contains("bookmark") })
        assertFalse(BrowserClearData.CLEARED.any { it.contains("settings") })
        assertEquals(listOf("bookmarks", "browser settings"), BrowserClearData.KEPT)
    }

    @Test
    fun testClearedListCoversEveryTrace() {
        assertEquals(5, BrowserClearData.CLEARED.size)
        assertEquals("history", BrowserClearData.CLEARED.first())
    }
}
