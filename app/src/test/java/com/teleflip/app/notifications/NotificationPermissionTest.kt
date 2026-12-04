// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.notifications

import android.os.Build
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPermissionTest {
    @Test
    fun testBelowApi33NeverRequests() {
        assertFalse(NotificationPermission.shouldRequest(Build.VERSION_CODES.S_V2, false))
        assertFalse(NotificationPermission.shouldRequest(Build.VERSION_CODES.S_V2, true))
    }

    @Test
    fun testApi33RequestsWhenNotGranted() {
        assertTrue(NotificationPermission.shouldRequest(Build.VERSION_CODES.TIRAMISU, false))
    }

    @Test
    fun testApi33SkipsWhenGranted() {
        assertFalse(NotificationPermission.shouldRequest(Build.VERSION_CODES.TIRAMISU, true))
    }

    @Test
    fun testAboveApi33RequestsWhenNotGranted() {
        assertTrue(NotificationPermission.shouldRequest(34, false))
        assertTrue(NotificationPermission.shouldRequest(36, false))
    }

    @Test
    fun testMinSdkIsTiramisu() {
        assertTrue(NotificationPermission.MIN_SDK == Build.VERSION_CODES.TIRAMISU)
    }
}
