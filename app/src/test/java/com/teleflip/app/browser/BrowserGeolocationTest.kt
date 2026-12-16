// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun testOnlyAnExplicitAllowShares() {
        assertTrue(BrowserGeolocation.allows(BrowserGeolocation.Choice.ALLOW))
        assertFalse(BrowserGeolocation.allows(BrowserGeolocation.Choice.DENY))
    }

    @Test
    fun testAsksOnlyWhileBrowserIsThere() {
        assertTrue(BrowserGeolocation.shouldAsk(activityGone = false))
        assertFalse(BrowserGeolocation.shouldAsk(activityGone = true))
    }

    @Test
    fun testAllowSharesWhileBrowserIsThere() {
        assertTrue(
            BrowserGeolocation.shouldShare(
                activityGone = false,
                BrowserGeolocation.Choice.ALLOW,
            ),
        )
    }

    @Test
    fun testDenyNeverShares() {
        assertFalse(
            BrowserGeolocation.shouldShare(
                activityGone = false,
                BrowserGeolocation.Choice.DENY,
            ),
        )
        assertFalse(
            BrowserGeolocation.shouldShare(
                activityGone = true,
                BrowserGeolocation.Choice.DENY,
            ),
        )
    }

    @Test
    fun testLateAllowAfterLeavingRefuses() {
        assertFalse(
            BrowserGeolocation.shouldShare(
                activityGone = true,
                BrowserGeolocation.Choice.ALLOW,
            ),
        )
    }
}
