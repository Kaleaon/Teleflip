// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows

@RunWith(AndroidJUnit4::class)
class BrowserNewWindowTest {
    @Test
    fun `web address loads in this window`() {
        assertEquals(
            BrowserNewWindow.Action.LOAD_IN_PLACE,
            BrowserNewWindow.actionFor("https://example.com/sign-in"),
        )
        assertEquals(
            BrowserNewWindow.Action.LOAD_IN_PLACE,
            BrowserNewWindow.actionFor("  http://example.com  "),
        )
        assertEquals(
            BrowserNewWindow.Action.LOAD_IN_PLACE,
            BrowserNewWindow.actionFor("https://t.me.evil.com/linkpoint_releases"),
        )
    }

    @Test
    fun `telegram deep link opens in TeleFlip`() {
        assertEquals(
            BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            BrowserNewWindow.actionFor("https://t.me/linkpoint_releases"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            BrowserNewWindow.actionFor("https://telegram.me/someuser"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            BrowserNewWindow.actionFor("https://www.t.me/someuser"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            BrowserNewWindow.actionFor("https://www.telegram.me/someuser"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            BrowserNewWindow.actionFor("tg://resolve?domain=linkpoint_releases"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            BrowserNewWindow.actionFor("tg://proxy?server=10.0.0.1&port=1080"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            BrowserNewWindow.actionFor("tg://login?token=abc123"),
        )
    }

    @Test
    fun `phone geo and market addresses go to external apps`() {
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("tel:+13095550100"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("mailto:joe@example.com"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("tg://join?invite=abc123"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("tg://msg?text=hello"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("geo:37.7749,-122.4194"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("market://details?id=com.example"),
        )
    }

    @Test
    fun `intent address uses sanitized intent uri action`() {
        assertEquals(
            BrowserNewWindow.Action.OPEN_INTENT_URI,
            BrowserNewWindow.actionFor("intent://scan/#Intent;scheme=zxing;end"),
        )
    }

    @Test
    fun `dangerous address is refused`() {
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("file:///data/data/com.teleflip.app/"),
        )
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("javascript:alert(1)"),
        )
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("data:text/html,<h1>hi</h1>"),
        )
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("content://com.example/secret"),
        )
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("about:config"),
        )
    }

    @Test
    fun `blank first address waits for the real one`() {
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor("about:blank"),
        )
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor("  ABOUT:BLANK  "),
        )
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor(""),
        )
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor(null),
        )
    }

    @Test
    fun `window opens only while browser is there`() {
        assertTrue(BrowserNewWindow.shouldOpen(activityGone = false))
        assertFalse(BrowserNewWindow.shouldOpen(activityGone = true))
    }

    @Test
    fun `real address applies while browser is there`() {
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.LOAD_IN_PLACE,
            ),
        )
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            ),
        )
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.OPEN_EXTERNALLY,
            ),
        )
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.OPEN_INTENT_URI,
            ),
        )
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.BLOCK,
            ),
        )
    }

    @Test
    fun `waiting address never applies`() {
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            ),
        )
    }

    @Test
    fun `late address after leaving applies nothing`() {
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.LOAD_IN_PLACE,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.OPEN_IN_TELEFLIP,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.OPEN_EXTERNALLY,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.OPEN_INTENT_URI,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.BLOCK,
            ),
        )
    }

    @Test
    fun `close goes back only while browser is there`() {
        assertTrue(BrowserNewWindow.shouldClose(activityGone = false))
        assertFalse(BrowserNewWindow.shouldClose(activityGone = true))
    }

    @Test
    fun `destroy synchronously detaches client and destroys pending capture WebView idempotently`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val mainWebView = WebView(activity)
        val controller = BrowserNewWindowController(mainWebView, activity) {}
        val transport = mainWebView.WebViewTransport()
        val msg = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport }

        assertTrue(controller.onCreateWindow(msg))
        val capture = requireNotNull(transport.webView)
        val originalClient = Shadows.shadowOf(capture).webViewClient

        controller.destroy()

        assertTrue(Shadows.shadowOf(capture).wasDestroyCalled())
        assertNotSame(originalClient, Shadows.shadowOf(capture).webViewClient)

        // Calling destroy() again is a safe no-op.
        controller.destroy()
    }

    @Test
    fun `null transport returns false without leaking pending capture`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val mainWebView = WebView(activity)
        val controller = BrowserNewWindowController(mainWebView, activity) {}
        val msg = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = null }

        assertFalse(controller.onCreateWindow(msg))
        controller.destroy()
    }

    @Test
    fun `new window telegram deep link launches MainActivity explicitly`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val mainWebView = WebView(activity)
        val controller = BrowserNewWindowController(mainWebView, activity) {}
        val transport = mainWebView.WebViewTransport()
        val msg = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport }

        assertTrue(controller.onCreateWindow(msg))
        val capture = requireNotNull(transport.webView)
        val client = Shadows.shadowOf(capture).webViewClient
        client.onPageStarted(capture, "https://t.me/linkpoint_releases", null)

        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse("https://t.me/linkpoint_releases"), started.data)
        assertEquals(MainActivity::class.java.name, started.component?.className)
        val expectedFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(expectedFlags, started.flags and expectedFlags)
    }

    @Test
    fun `openInTeleFlip launches MainActivity with explicit ACTION_VIEW intent`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        openInTeleFlip(activity, "tg://resolve?domain=linkpoint_releases")

        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse("tg://resolve?domain=linkpoint_releases"), started.data)
        assertEquals(MainActivity::class.java.name, started.component?.className)
        val expectedFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(expectedFlags, started.flags and expectedFlags)
    }
}
