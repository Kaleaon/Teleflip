package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserSerifFontFamilyTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals("sans-serif", BrowserSerifFontFamily.effective("sans-serif", allowFamilyChoice = true))
        assertEquals("monospace", BrowserSerifFontFamily.effective("monospace", allowFamilyChoice = true))
        assertEquals("serif", BrowserSerifFontFamily.effective("serif", allowFamilyChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals("serif", BrowserSerifFontFamily.effective("sans-serif", allowFamilyChoice = false))
        assertEquals("serif", BrowserSerifFontFamily.effective("monospace", allowFamilyChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals("sans-serif", BrowserSerifFontFamily.next("serif"))
        assertEquals("monospace", BrowserSerifFontFamily.next("sans-serif"))
        assertEquals("serif", BrowserSerifFontFamily.next("monospace"))
        assertEquals("monospace", BrowserSerifFontFamily.sanitize(" Monospace "))
        assertEquals("serif", BrowserSerifFontFamily.sanitize("cursive"))
        assertEquals("serif", BrowserSerifFontFamily.sanitize(""))
        assertEquals("serif", BrowserSerifFontFamily.sanitize(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Serif font: Serif", BrowserSerifFontFamily.menuLabel("serif"))
        assertEquals("🔠 Serif font: Monospace", BrowserSerifFontFamily.menuLabel("monospace"))
        assertEquals(
            "Serif font Sans-serif — shown where pages ask for serif",
            BrowserSerifFontFamily.announcement("sans-serif"),
        )
    }
}
