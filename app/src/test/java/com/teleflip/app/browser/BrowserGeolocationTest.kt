// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserGeolocationTest {
    @Test
    fun testWithPhonePermissionJoeIsAsked() {
        assertEquals(
            BrowserGeolocation.Action.ASK,
            BrowserGeolocation.decide(hasLocationPermission = true),
        )
    }

    @Test
    fun testWithoutPhonePermissionThePageIsRefusedAtOnce() {
        assertEquals(
            BrowserGeolocation.Action.DENY_NO_PERMISSION,
            BrowserGeolocation.decide(hasLocationPermission = false),
        )
    }

    @Test
    fun testOriginLabelDropsSchemeAndTrailingSlash() {
        assertEquals("example.com", BrowserGeolocation.originLabel("https://example.com/"))
        assertEquals("maps.example.com:8443", BrowserGeolocation.originLabel("https://maps.example.com:8443"))
    }

    @Test
    fun testOriginLabelKeepsAPlainHostAsIs() {
        assertEquals("example.com", BrowserGeolocation.originLabel(" example.com "))
    }

    @Test
    fun testBlankOriginNeverBecomesAnEmptyQuestion() {
        assertEquals("This site", BrowserGeolocation.originLabel(null))
        assertEquals("This site", BrowserGeolocation.originLabel(""))
        assertEquals("This site", BrowserGeolocation.originLabel("https://"))
    }
}
