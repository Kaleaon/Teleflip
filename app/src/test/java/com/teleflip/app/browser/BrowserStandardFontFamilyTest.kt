package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserStandardFontFamilyTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals("serif", BrowserStandardFontFamily.effective("serif", allowFamilyChoice = true))
        assertEquals("monospace", BrowserStandardFontFamily.effective("monospace", allowFamilyChoice = true))
        assertEquals("sans-serif", BrowserStandardFontFamily.effective("sans-serif", allowFamilyChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals("sans-serif", BrowserStandardFontFamily.effective("serif", allowFamilyChoice = false))
        assertEquals("sans-serif", BrowserStandardFontFamily.effective("monospace", allowFamilyChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals("serif", BrowserStandardFontFamily.next("sans-serif"))
        assertEquals("monospace", BrowserStandardFontFamily.next("serif"))
        assertEquals("sans-serif", BrowserStandardFontFamily.next("monospace"))
        assertEquals("serif", BrowserStandardFontFamily.sanitize(" Serif "))
        assertEquals("sans-serif", BrowserStandardFontFamily.sanitize("cursive"))
        assertEquals("sans-serif", BrowserStandardFontFamily.sanitize(""))
        assertEquals("sans-serif", BrowserStandardFontFamily.sanitize(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Standard font: Sans-serif", BrowserStandardFontFamily.menuLabel("sans-serif"))
        assertEquals("🔠 Standard font: Serif", BrowserStandardFontFamily.menuLabel("serif"))
        assertEquals(
            "Standard font Monospace — shown where a page names no font",
            BrowserStandardFontFamily.announcement("monospace"),
        )
    }
}
