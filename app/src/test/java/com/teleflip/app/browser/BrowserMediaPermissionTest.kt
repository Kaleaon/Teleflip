// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserMediaPermissionTest {
    private val camera = BrowserMediaPermission.RESOURCE_VIDEO_CAPTURE
    private val microphone = BrowserMediaPermission.RESOURCE_AUDIO_CAPTURE

    @Test
    fun testCameraAsksWhenPhonePermissionPresent() {
        assertEquals(
            BrowserMediaPermission.Action.Ask(BrowserMediaPermission.Device.CAMERA, listOf(camera)),
            BrowserMediaPermission.decide(listOf(camera), hasCameraPermission = true, hasMicrophonePermission = false),
        )
    }

    @Test
    fun testMicrophoneAsksWhenPhonePermissionPresent() {
        assertEquals(
            BrowserMediaPermission.Action.Ask(BrowserMediaPermission.Device.MICROPHONE, listOf(microphone)),
            BrowserMediaPermission.decide(listOf(microphone), hasCameraPermission = false, hasMicrophonePermission = true),
        )
    }

    @Test
    fun testBothAskTogetherWhenBothPermissionsPresent() {
        assertEquals(
            BrowserMediaPermission.Action.Ask(
                BrowserMediaPermission.Device.CAMERA_AND_MICROPHONE,
                listOf(camera, microphone),
            ),
            BrowserMediaPermission.decide(
                listOf(microphone, camera),
                hasCameraPermission = true,
                hasMicrophonePermission = true,
            ),
        )
    }

    @Test
    fun testOnlyThePermittedDeviceIsOffered() {
        assertEquals(
            BrowserMediaPermission.Action.Ask(BrowserMediaPermission.Device.MICROPHONE, listOf(microphone)),
            BrowserMediaPermission.decide(
                listOf(camera, microphone),
                hasCameraPermission = false,
                hasMicrophonePermission = true,
            ),
        )
    }

    @Test
    fun testMissingPhonePermissionRefusesAtOnce() {
        assertEquals(
            BrowserMediaPermission.Action.DenyNoPermission,
            BrowserMediaPermission.decide(listOf(camera), hasCameraPermission = false, hasMicrophonePermission = true),
        )
    }

    @Test
    fun testAnythingElseIsRefusedOutright() {
        assertEquals(
            BrowserMediaPermission.Action.DenyUnsupported,
            BrowserMediaPermission.decide(
                listOf("android.webkit.resource.PROTECTED_MEDIA_ID", "android.webkit.resource.MIDI_SYSEX"),
                hasCameraPermission = true,
                hasMicrophonePermission = true,
            ),
        )
        assertEquals(
            BrowserMediaPermission.Action.DenyUnsupported,
            BrowserMediaPermission.decide(emptyList(), hasCameraPermission = true, hasMicrophonePermission = true),
        )
    }

    @Test
    fun testUnsupportedExtrasNeverRideAlongWithAYes() {
        assertEquals(
            BrowserMediaPermission.Action.Ask(BrowserMediaPermission.Device.CAMERA, listOf(camera)),
            BrowserMediaPermission.decide(
                listOf(camera, "android.webkit.resource.PROTECTED_MEDIA_ID"),
                hasCameraPermission = true,
                hasMicrophonePermission = true,
            ),
        )
    }

    @Test
    fun testOnlyAnExplicitAllowGrants() {
        assertTrue(BrowserMediaPermission.allows(BrowserMediaPermission.Choice.ALLOW))
        assertFalse(BrowserMediaPermission.allows(BrowserMediaPermission.Choice.DENY))
    }

    @Test
    fun testAsksOnlyWhileBrowserIsThere() {
        assertTrue(BrowserMediaPermission.shouldAsk(activityGone = false))
        assertFalse(BrowserMediaPermission.shouldAsk(activityGone = true))
    }

    @Test
    fun testAllowGrantsWhileBrowserIsThere() {
        assertTrue(
            BrowserMediaPermission.shouldGrant(
                activityGone = false,
                BrowserMediaPermission.Choice.ALLOW,
            ),
        )
    }

    @Test
    fun testDenyNeverGrants() {
        assertFalse(
            BrowserMediaPermission.shouldGrant(
                activityGone = false,
                BrowserMediaPermission.Choice.DENY,
            ),
        )
        assertFalse(
            BrowserMediaPermission.shouldGrant(
                activityGone = true,
                BrowserMediaPermission.Choice.DENY,
            ),
        )
    }

    @Test
    fun testLateAllowAfterLeavingRefuses() {
        assertFalse(
            BrowserMediaPermission.shouldGrant(
                activityGone = true,
                BrowserMediaPermission.Choice.ALLOW,
            ),
        )
    }
}
