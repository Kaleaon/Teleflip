package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserFixedFontFamilyTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals("sans-serif", BrowserFixedFontFamily.effective("sans-serif", allowFamilyChoice = true))
        assertEquals("serif", BrowserFixedFontFamily.effective("serif", allowFamilyChoice = true))
        assertEquals("monospace", BrowserFixedFontFamily.effective("monospace", allowFamilyChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals("monospace", BrowserFixedFontFamily.effective("sans-serif", allowFamilyChoice = false))
        assertEquals("monospace", BrowserFixedFontFamily.effective("serif", allowFamilyChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals("sans-serif", BrowserFixedFontFamily.next("monospace"))
        assertEquals("serif", BrowserFixedFontFamily.next("sans-serif"))
        assertEquals("monospace", BrowserFixedFontFamily.next("serif"))
        assertEquals("serif", BrowserFixedFontFamily.sanitize(" Serif "))
        assertEquals("monospace", BrowserFixedFontFamily.sanitize("cursive"))
        assertEquals("monospace", BrowserFixedFontFamily.sanitize(""))
        assertEquals("monospace", BrowserFixedFontFamily.sanitize(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Fixed font: Monospace", BrowserFixedFontFamily.menuLabel("monospace"))
        assertEquals("🔠 Fixed font: Serif", BrowserFixedFontFamily.menuLabel("serif"))
        assertEquals(
            "Fixed font Sans-serif — shown for code and preformatted text",
            BrowserFixedFontFamily.announcement("sans-serif"),
        )
    }
}
