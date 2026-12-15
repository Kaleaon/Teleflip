package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserNightModeTest {
    @Test
    fun testWebPagesQualify() {
        assertTrue(BrowserNightMode.appliesTo("https://example.com/a?x=1#top"))
        assertTrue(BrowserNightMode.appliesTo("http://example.com/"))
        assertTrue(BrowserNightMode.appliesTo(" HTTPS://example.com/ "))
    }

    @Test
    fun testNonWebAndHostlessPagesAreLeftAlone() {
        assertFalse(BrowserNightMode.appliesTo("view-source:https://example.com/"))
        assertFalse(BrowserNightMode.appliesTo("about:blank"))
        assertFalse(BrowserNightMode.appliesTo("data:text/html,hi"))
        assertFalse(BrowserNightMode.appliesTo("file:///sdcard/x.html"))
        assertFalse(BrowserNightMode.appliesTo("https:///no-host"))
        assertFalse(BrowserNightMode.appliesTo(""))
        assertFalse(BrowserNightMode.appliesTo(null))
    }

    @Test
    fun testOnScriptInvertsPageAndRestoresMedia() {
        val script = BrowserNightMode.scriptFor(enabled = true)
        assertTrue(script.contains("teleflip-night-mode"))
        assertTrue(script.contains("html{filter:invert(1) hue-rotate(180deg)"))
        assertTrue(script.contains("img,video,canvas,picture{filter:invert(1) hue-rotate(180deg)}"))
        // Idempotent: any previous element is removed first.
        assertTrue(script.contains("old.remove()"))
    }

    @Test
    fun testOffScriptOnlyRemovesTheElement() {
        val script = BrowserNightMode.scriptFor(enabled = false)
        assertTrue(script.contains("teleflip-night-mode"))
        assertTrue(script.contains("old.remove()"))
        assertFalse(script.contains("invert"))
        assertFalse(script.contains("createElement"))
    }
}
