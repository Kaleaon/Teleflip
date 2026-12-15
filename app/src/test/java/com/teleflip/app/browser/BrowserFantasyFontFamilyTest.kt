package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserFantasyFontFamilyTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals("sans-serif", BrowserFantasyFontFamily.effective("sans-serif", allowFamilyChoice = true))
        assertEquals("serif", BrowserFantasyFontFamily.effective("serif", allowFamilyChoice = true))
        assertEquals("fantasy", BrowserFantasyFontFamily.effective("fantasy", allowFamilyChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals("fantasy", BrowserFantasyFontFamily.effective("sans-serif", allowFamilyChoice = false))
        assertEquals("fantasy", BrowserFantasyFontFamily.effective("serif", allowFamilyChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals("sans-serif", BrowserFantasyFontFamily.next("fantasy"))
        assertEquals("serif", BrowserFantasyFontFamily.next("sans-serif"))
        assertEquals("fantasy", BrowserFantasyFontFamily.next("serif"))
        assertEquals("serif", BrowserFantasyFontFamily.sanitize(" Serif "))
        assertEquals("fantasy", BrowserFantasyFontFamily.sanitize("cursive"))
        assertEquals("fantasy", BrowserFantasyFontFamily.sanitize(""))
        assertEquals("fantasy", BrowserFantasyFontFamily.sanitize(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Fantasy font: Fantasy", BrowserFantasyFontFamily.menuLabel("fantasy"))
        assertEquals("🔠 Fantasy font: Sans-serif", BrowserFantasyFontFamily.menuLabel("sans-serif"))
        assertEquals(
            "Fantasy font Serif — shown where pages ask for fantasy",
            BrowserFantasyFontFamily.announcement("serif"),
        )
    }
}
