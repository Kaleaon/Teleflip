// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.Manifest
import android.webkit.GeolocationPermissions
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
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

    @Test
    fun testDestroyDismissesDialogAndDeniesSilentlyOnce() {
        val activity =
            Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        Shadows.shadowOf(activity.application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val announcements = mutableListOf<String>()
        val controller = BrowserGeolocationController(WebView(activity), activity) { announcements.add(it) }
        val callback = mock(GeolocationPermissions.Callback::class.java)

        controller.onShowPrompt("https://maps.example.com/", callback)
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)

        controller.destroy()
        controller.destroy()

        assertFalse(dialog.isShowing)
        assertTrue(announcements.isEmpty())
        verify(callback, times(1)).invoke("https://maps.example.com/", false, false)
        verifyNoMoreInteractions(callback)
    }
}
