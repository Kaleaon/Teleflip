// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.ui.StatusMessageDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows

@RunWith(AndroidJUnit4::class)
class BrowserIntentUriHandlerTest {
    @Before
    fun setUp() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
    }

    @Test
    fun testPureValidationAllowsOnlyViewOrNullAction() {
        assertTrue(BrowserIntentUriHandler.isAllowedAction(null))
        assertTrue(BrowserIntentUriHandler.isAllowedAction(Intent.ACTION_VIEW))
        assertFalse(BrowserIntentUriHandler.isAllowedAction(Intent.ACTION_CALL))
        assertFalse(BrowserIntentUriHandler.isAllowedAction(Intent.ACTION_DIAL))
        assertFalse(BrowserIntentUriHandler.isAllowedAction(Intent.ACTION_SEND))
        assertFalse(BrowserIntentUriHandler.isAllowedAction(""))
    }

    @Test
    fun testPureValidationRejectsNestedIntentAndDangerousSchemes() {
        assertTrue(BrowserIntentUriHandler.isAllowedDataScheme(null))
        assertTrue(BrowserIntentUriHandler.isAllowedDataScheme(""))
        assertTrue(BrowserIntentUriHandler.isAllowedDataScheme("https"))
        assertTrue(BrowserIntentUriHandler.isAllowedDataScheme("zxing"))
        assertTrue(BrowserIntentUriHandler.isAllowedDataScheme("geo"))
        assertTrue(BrowserIntentUriHandler.isAllowedDataScheme("market"))

        assertFalse(BrowserIntentUriHandler.isAllowedDataScheme("intent"))
        assertFalse(BrowserIntentUriHandler.isAllowedDataScheme("INTENT"))
        assertFalse(BrowserIntentUriHandler.isAllowedDataScheme("file"))
        assertFalse(BrowserIntentUriHandler.isAllowedDataScheme("javascript"))
        assertFalse(BrowserIntentUriHandler.isAllowedDataScheme("data"))
        assertFalse(BrowserIntentUriHandler.isAllowedDataScheme("content"))
    }

    @Test
    fun testSafeFallbackUrlAcceptsOnlyHttpAndHttps() {
        assertEquals(
            "https://example.com/fallback?a=1",
            BrowserIntentUriHandler.safeFallbackUrl("  https://example.com/fallback?a=1  "),
        )
        assertEquals(
            "http://example.com/page",
            BrowserIntentUriHandler.safeFallbackUrl("http://example.com/page"),
        )

        assertNull(BrowserIntentUriHandler.safeFallbackUrl(null))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl(""))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("about:blank"))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("file:///etc/passwd"))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("javascript:alert(1)"))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("data:text/html,<h1>hi</h1>"))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("content://com.example/1"))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("https://"))
        assertNull(BrowserIntentUriHandler.safeFallbackUrl("https://example.com/bad url"))
    }

    @Test
    fun testComponentInjectionAndSelectorAndGrantFlagsAreStrippedAndBrowsableAdded() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val grantAll =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        val rawUrl =
            "intent://maps.example/place#Intent;" +
                "scheme=https;" +
                "component=com.teleflip.app/.SecretActivity;" +
                "launchFlags=0x${Integer.toHexString(grantAll or Intent.FLAG_ACTIVITY_NEW_TASK)};" +
                "SEL;action=android.intent.action.SEND;end;" +
                "end"

        var fallbackCalled = false
        BrowserIntentUriHandler.handleIntentUri(activity, rawUrl) { fallbackCalled = true }

        assertFalse(fallbackCalled)
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertNull(started.component)
        assertNull(started.selector)
        assertEquals(0, started.flags and grantAll)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(started.categories?.contains(Intent.CATEGORY_BROWSABLE) == true)
    }

    @Test
    fun testNestedIntentAndDangerousSchemesAreBlocked() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val blockedUrls =
            listOf(
                "intent://evil#Intent;scheme=intent;end",
                "intent:///sdcard/secret.txt#Intent;scheme=file;end",
                "intent://alert(1)#Intent;scheme=javascript;end",
                "intent://text/html,hi#Intent;scheme=data;end",
                "intent://com.example/1#Intent;scheme=content;end",
                "intent://call#Intent;action=android.intent.action.CALL;end",
            )

        for (url in blockedUrls) {
            StatusMessageDispatcher.clearDispatchedStatusesForTesting()
            var fallbackCalled = false
            BrowserIntentUriHandler.handleIntentUri(activity, url) { fallbackCalled = true }

            assertFalse("Fallback should not run for $url", fallbackCalled)
            assertNull("Activity should not start for $url", Shadows.shadowOf(activity).nextStartedActivity)
            val status = StatusMessageDispatcher.latestDispatchedStatusForTesting()
            assertNotNull("Expected error status for $url", status)
            assertTrue(status!!.isError)
        }
    }

    @Test
    fun testHttpAndHttpsFallbackInvokedOnActivityNotFoundException() {
        val base = Robolectric.buildActivity(Activity::class.java).setup().get()
        val context = throwingContext(base) { throw ActivityNotFoundException("No handler") }

        val fallbacks = mutableListOf<String>()
        BrowserIntentUriHandler.handleIntentUri(
            context,
            "intent://scan/#Intent;scheme=zxing;S.browser_fallback_url=https%3A%2F%2Fexample.com%2Fweb;end",
        ) { fallbacks.add(it) }
        BrowserIntentUriHandler.handleIntentUri(
            context,
            "intent://scan/#Intent;scheme=zxing;S.browser_fallback_url=http%3A%2F%2Fexample.com%2Fplain;end",
        ) { fallbacks.add(it) }

        assertEquals(
            listOf("https://example.com/web", "http://example.com/plain"),
            fallbacks,
        )
        assertNull(StatusMessageDispatcher.latestDispatchedStatusForTesting())
    }

    @Test
    fun testUnsafeFallbackUrlsRejectedOnActivityNotFoundException() {
        val base = Robolectric.buildActivity(Activity::class.java).setup().get()
        val context = throwingContext(base) { throw ActivityNotFoundException("No handler") }
        val unsafeFallbacks =
            listOf(
                "file%3A%2F%2F%2Fetc%2Fpasswd",
                "javascript%3Aalert(1)",
                "about%3Ablank",
                "data%3Atext%2Fhtml%2Chi",
                "content%3A%2F%2Fcom.example%2F1",
                "intent%3A%2F%2Fscan%2F%23Intent%3Bscheme%3Dzxing%3Bend",
            )

        for (encoded in unsafeFallbacks) {
            StatusMessageDispatcher.clearDispatchedStatusesForTesting()
            var fallbackCalled = false
            BrowserIntentUriHandler.handleIntentUri(
                context,
                "intent://scan/#Intent;scheme=zxing;S.browser_fallback_url=$encoded;end",
            ) { fallbackCalled = true }

            assertFalse("Unsafe fallback should be rejected: $encoded", fallbackCalled)
            val status = StatusMessageDispatcher.latestDispatchedStatusForTesting()
            assertNotNull(status)
            assertEquals("No app can open this link", status!!.message)
            assertTrue(status.isError)
        }
    }

    @Test
    fun testMalformedUriDisplaysErrorStatusWithoutCrashing() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var fallbackCalled = false

        // Malformed typed extra triggers URISyntaxException in Intent.parseUri.
        BrowserIntentUriHandler.handleIntentUri(
            activity,
            "intent://bad#Intent;scheme=zxing;i.count=notanint;end",
        ) { fallbackCalled = true }

        assertFalse(fallbackCalled)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        val status = StatusMessageDispatcher.latestDispatchedStatusForTesting()
        assertNotNull(status)
        assertTrue(status!!.isError)
    }

    @Test
    fun testSecurityExceptionDisplaysErrorStatusWithoutCrashing() {
        val base = Robolectric.buildActivity(Activity::class.java).setup().get()
        val context = throwingContext(base) { throw SecurityException("Permission denied") }
        var fallbackCalled = false

        BrowserIntentUriHandler.handleIntentUri(
            context,
            "intent://scan/#Intent;scheme=zxing;S.browser_fallback_url=https%3A%2F%2Fexample.com;end",
        ) { fallbackCalled = true }

        assertFalse(fallbackCalled)
        val status = StatusMessageDispatcher.latestDispatchedStatusForTesting()
        assertNotNull(status)
        assertEquals("No app can open this link", status!!.message)
        assertTrue(status.isError)
    }

    private fun throwingContext(
        base: Context,
        onStart: (Intent) -> Unit,
    ): Context =
        object : ContextWrapper(base) {
            override fun startActivity(intent: Intent) {
                onStart(intent)
            }
        }
}
