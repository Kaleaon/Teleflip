package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserSansSerifFontFamilyTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals("serif", BrowserSansSerifFontFamily.effective("serif", allowFamilyChoice = true))
        assertEquals("monospace", BrowserSansSerifFontFamily.effective("monospace", allowFamilyChoice = true))
        assertEquals("sans-serif", BrowserSansSerifFontFamily.effective("sans-serif", allowFamilyChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals("sans-serif", BrowserSansSerifFontFamily.effective("serif", allowFamilyChoice = false))
        assertEquals("sans-serif", BrowserSansSerifFontFamily.effective("monospace", allowFamilyChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals("serif", BrowserSansSerifFontFamily.next("sans-serif"))
        assertEquals("monospace", BrowserSansSerifFontFamily.next("serif"))
        assertEquals("sans-serif", BrowserSansSerifFontFamily.next("monospace"))
        assertEquals("monospace", BrowserSansSerifFontFamily.sanitize(" Monospace "))
        assertEquals("sans-serif", BrowserSansSerifFontFamily.sanitize("cursive"))
        assertEquals("sans-serif", BrowserSansSerifFontFamily.sanitize(""))
        assertEquals("sans-serif", BrowserSansSerifFontFamily.sanitize(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Sans-serif font: Sans-serif", BrowserSansSerifFontFamily.menuLabel("sans-serif"))
        assertEquals("🔠 Sans-serif font: Monospace", BrowserSansSerifFontFamily.menuLabel("monospace"))
        assertEquals(
            "Sans-serif font Serif — shown where pages ask for sans-serif",
            BrowserSansSerifFontFamily.announcement("serif"),
        )
    }
}
