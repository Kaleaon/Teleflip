package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserCursiveFontFamilyTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals("sans-serif", BrowserCursiveFontFamily.effective("sans-serif", allowFamilyChoice = true))
        assertEquals("serif", BrowserCursiveFontFamily.effective("serif", allowFamilyChoice = true))
        assertEquals("cursive", BrowserCursiveFontFamily.effective("cursive", allowFamilyChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals("cursive", BrowserCursiveFontFamily.effective("sans-serif", allowFamilyChoice = false))
        assertEquals("cursive", BrowserCursiveFontFamily.effective("serif", allowFamilyChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals("sans-serif", BrowserCursiveFontFamily.next("cursive"))
        assertEquals("serif", BrowserCursiveFontFamily.next("sans-serif"))
        assertEquals("cursive", BrowserCursiveFontFamily.next("serif"))
        assertEquals("serif", BrowserCursiveFontFamily.sanitize(" Serif "))
        assertEquals("cursive", BrowserCursiveFontFamily.sanitize("fantasy"))
        assertEquals("cursive", BrowserCursiveFontFamily.sanitize(""))
        assertEquals("cursive", BrowserCursiveFontFamily.sanitize(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Cursive font: Cursive", BrowserCursiveFontFamily.menuLabel("cursive"))
        assertEquals("🔠 Cursive font: Sans-serif", BrowserCursiveFontFamily.menuLabel("sans-serif"))
        assertEquals(
            "Cursive font Serif — shown where pages ask for cursive",
            BrowserCursiveFontFamily.announcement("serif"),
        )
    }
}
