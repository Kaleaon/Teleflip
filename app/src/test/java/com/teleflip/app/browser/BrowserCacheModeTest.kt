package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserCacheModeTest {
    @Test
    fun testCycleWrapsThroughTheModes() {
        assertEquals(1, BrowserCacheMode.next(-1))
        assertEquals(2, BrowserCacheMode.next(1))
        assertEquals(-1, BrowserCacheMode.next(2))
    }

    @Test
    fun testUnknownValuesSanitizeToDefault() {
        assertEquals(-1, BrowserCacheMode.sanitize(0))
        assertEquals(-1, BrowserCacheMode.sanitize(3))
        assertEquals(-1, BrowserCacheMode.sanitize(99))
        assertEquals(1, BrowserCacheMode.next(3))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(1, BrowserCacheMode.effective(storedMode = 1, allowCacheChoice = true))
        assertEquals(-1, BrowserCacheMode.effective(storedMode = 1, allowCacheChoice = false))
        assertEquals(-1, BrowserCacheMode.effective(storedMode = 3, allowCacheChoice = true))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🗄 Cache: Default", BrowserCacheMode.menuLabel(-1))
        assertEquals("🗄 Cache: Prefer saved pages", BrowserCacheMode.menuLabel(1))
        assertEquals("Cache Always fresh", BrowserCacheMode.announcement(2, privateModeOn = false))
        assertEquals("Cache Default", BrowserCacheMode.announcement(99, privateModeOn = false))
    }

    @Test
    fun testAnnouncementAdmitsPrivateModeDefersTheChoice() {
        assertEquals(
            "Cache Prefer saved pages when private is off",
            BrowserCacheMode.announcement(1, privateModeOn = true),
        )
    }
}
