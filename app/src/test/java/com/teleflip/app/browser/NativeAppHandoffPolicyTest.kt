// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import com.teleflip.app.browser.NativeAppHandoffPolicy.ResolvedHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeAppHandoffPolicyTest {
    @Test
    fun testIsWebUrlAcceptsHttpAndHttps() {
        assertTrue(NativeAppHandoffPolicy.isWebUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(NativeAppHandoffPolicy.isWebUrl("http://old.reddit.com/r/android"))
        assertTrue(NativeAppHandoffPolicy.isWebUrl("  HTTPS://M.FACEBOOK.COM/page  "))
    }

    @Test
    fun testIsWebUrlRejectsNonWebAndDangerousSchemes() {
        assertFalse(NativeAppHandoffPolicy.isWebUrl("about:blank"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("tg://resolve?domain=teleflip"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("tel:+13095551234"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("mailto:joe@example.com"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("file:///sdcard/secret.txt"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("javascript:alert(1)"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("data:text/html,<h1>hi</h1>"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl(""))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("   "))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("example.com"))
        assertFalse(NativeAppHandoffPolicy.isWebUrl("https://"))
    }

    @Test
    fun testSelectNonBrowserHandlerSkipsBrowsersOwnPackageAndSystemResolver() {
        val browsers = setOf("com.android.chrome", "org.mozilla.firefox", "com.android.browser")
        val youtube = ResolvedHandler("com.google.android.youtube", "com.google.android.youtube.UrlActivity")
        val candidates =
            listOf(
                ResolvedHandler("com.android.chrome", "com.google.android.apps.chrome.IntentDispatcher"),
                ResolvedHandler("com.teleflip.app", "com.teleflip.app.MainActivity"),
                ResolvedHandler("android", "com.android.internal.app.ResolverActivity"),
                ResolvedHandler("org.mozilla.firefox", "org.mozilla.fenix.IntentReceiverActivity"),
                youtube,
            )

        assertEquals(
            youtube,
            NativeAppHandoffPolicy.selectNonBrowserHandler(
                candidates = candidates,
                browserPackages = browsers,
                ownPackageName = "com.teleflip.app",
            ),
        )
    }

    @Test
    fun testSelectNonBrowserHandlerReturnsNullWhenOnlyBrowsersOrInvalidHandlersMatch() {
        val browsers = setOf("com.android.chrome", "com.android.browser")
        val candidates =
            listOf(
                ResolvedHandler("com.android.chrome", "com.google.android.apps.chrome.IntentDispatcher"),
                ResolvedHandler("com.android.browser", "com.android.browser.BrowserActivity"),
                ResolvedHandler("com.teleflip.app", "com.teleflip.app.MainActivity"),
                ResolvedHandler("com.example.private", "com.example.private.InternalActivity", exported = false),
                ResolvedHandler("", "com.example.MissingPkg"),
                ResolvedHandler("com.example.missing", ""),
            )

        assertNull(
            NativeAppHandoffPolicy.selectNonBrowserHandler(
                candidates = candidates,
                browserPackages = browsers,
                ownPackageName = "com.teleflip.app",
            ),
        )
    }
}
