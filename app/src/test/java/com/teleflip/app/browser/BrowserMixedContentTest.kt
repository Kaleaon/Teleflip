package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserMixedContentTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserMixedContent.effective(storedEnabled = true, allowMixedContentToggle = true))
        assertFalse(BrowserMixedContent.effective(storedEnabled = false, allowMixedContentToggle = true))
    }

    @Test
    fun testMiniAppsNeverEnableMixedContent() {
        assertFalse(BrowserMixedContent.effective(storedEnabled = true, allowMixedContentToggle = false))
        assertFalse(BrowserMixedContent.effective(storedEnabled = false, allowMixedContentToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("🔓 Mixed content: on", BrowserMixedContent.menuLabel(true))
        assertEquals("🔓 Mixed content: off", BrowserMixedContent.menuLabel(false))
        assertEquals(
            "Mixed content on — insecure parts of secure pages can load",
            BrowserMixedContent.announcement(true),
        )
        assertEquals(
            "Mixed content off — insecure parts of secure pages are blocked",
            BrowserMixedContent.announcement(false),
        )
    }
}
