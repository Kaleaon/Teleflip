package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserLayoutAlgorithmTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals("single-column", BrowserLayoutAlgorithm.effective("single-column", allowLayoutChoice = true))
        assertEquals("normal", BrowserLayoutAlgorithm.effective("normal", allowLayoutChoice = true))
        assertEquals("text-autosizing", BrowserLayoutAlgorithm.effective("text-autosizing", allowLayoutChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals("text-autosizing", BrowserLayoutAlgorithm.effective("single-column", allowLayoutChoice = false))
        assertEquals("text-autosizing", BrowserLayoutAlgorithm.effective("normal", allowLayoutChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals("single-column", BrowserLayoutAlgorithm.next("text-autosizing"))
        assertEquals("normal", BrowserLayoutAlgorithm.next("single-column"))
        assertEquals("text-autosizing", BrowserLayoutAlgorithm.next("normal"))
        assertEquals("single-column", BrowserLayoutAlgorithm.sanitize(" Single-Column "))
        assertEquals("text-autosizing", BrowserLayoutAlgorithm.sanitize("narrow-columns"))
        assertEquals("text-autosizing", BrowserLayoutAlgorithm.sanitize(""))
        assertEquals("text-autosizing", BrowserLayoutAlgorithm.sanitize(null))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("📰 Page layout: Text autosizing", BrowserLayoutAlgorithm.menuLabel("text-autosizing"))
        assertEquals("📰 Page layout: Single column", BrowserLayoutAlgorithm.menuLabel("single-column"))
        assertEquals(
            "Page layout Normal — pages lay out as written",
            BrowserLayoutAlgorithm.announcement("normal"),
        )
    }
}
