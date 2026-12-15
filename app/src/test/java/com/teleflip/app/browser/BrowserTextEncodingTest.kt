package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserTextEncodingTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals(
            BrowserTextEncoding.SHIFT_JIS,
            BrowserTextEncoding.effective(BrowserTextEncoding.SHIFT_JIS, allowEncodingChoice = true),
        )
        assertEquals(
            BrowserTextEncoding.UTF_8,
            BrowserTextEncoding.effective(BrowserTextEncoding.UTF_8, allowEncodingChoice = true),
        )
    }

    @Test
    fun testMiniAppsAlwaysKeepUtf8() {
        assertEquals(
            BrowserTextEncoding.UTF_8,
            BrowserTextEncoding.effective(BrowserTextEncoding.SHIFT_JIS, allowEncodingChoice = false),
        )
        assertEquals(
            BrowserTextEncoding.UTF_8,
            BrowserTextEncoding.effective(BrowserTextEncoding.ISO_8859_1, allowEncodingChoice = false),
        )
    }

    @Test
    fun testCycleWrapsAndUnknownIdsFallBack() {
        assertEquals(BrowserTextEncoding.ISO_8859_1, BrowserTextEncoding.UTF_8.next())
        assertEquals(BrowserTextEncoding.UTF_8, BrowserTextEncoding.SHIFT_JIS.next())
        assertEquals(BrowserTextEncoding.WINDOWS_1252, BrowserTextEncoding.fromId("windows-1252"))
        assertEquals(BrowserTextEncoding.UTF_8, BrowserTextEncoding.fromId("bogus"))
        assertEquals(BrowserTextEncoding.UTF_8, BrowserTextEncoding.fromId(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔤 Text encoding: UTF-8", BrowserTextEncoding.menuLabel(BrowserTextEncoding.UTF_8))
        assertEquals(
            "Text encoding Shift_JIS — pages that declare none are read as Shift_JIS",
            BrowserTextEncoding.announcement(BrowserTextEncoding.SHIFT_JIS),
        )
    }
}
