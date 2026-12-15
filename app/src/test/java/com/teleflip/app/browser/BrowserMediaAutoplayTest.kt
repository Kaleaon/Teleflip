package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserMediaAutoplayTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserMediaAutoplay.effective(storedEnabled = true, allowMediaAutoplayToggle = true))
        assertFalse(BrowserMediaAutoplay.effective(storedEnabled = false, allowMediaAutoplayToggle = true))
    }

    @Test
    fun testMiniAppsNeverEnableMediaAutoplay() {
        assertFalse(BrowserMediaAutoplay.effective(storedEnabled = true, allowMediaAutoplayToggle = false))
        assertFalse(BrowserMediaAutoplay.effective(storedEnabled = false, allowMediaAutoplayToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("▶️ Media autoplay: on", BrowserMediaAutoplay.menuLabel(true))
        assertEquals("▶️ Media autoplay: off", BrowserMediaAutoplay.menuLabel(false))
        assertEquals(
            "Media autoplay on — sites can play audio and video on their own",
            BrowserMediaAutoplay.announcement(true),
        )
        assertEquals(
            "Media autoplay off — audio and video wait for a key press",
            BrowserMediaAutoplay.announcement(false),
        )
    }
}
