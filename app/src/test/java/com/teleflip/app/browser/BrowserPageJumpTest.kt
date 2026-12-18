// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class BrowserPageJumpTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        RecordingShadowWebView.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        BrowserStorage.setJavaScriptEnabled(context, true)
    }

    @Test
    fun `a jump that can move names the edge it lands on`() {
        assertEquals(
            "Top of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = true, canScrollAwayFromEdge = true),
        )
        assertEquals(
            "Bottom of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = true, canScrollAwayFromEdge = true),
        )
    }

    @Test
    fun `a jump from the far edge still names its landing edge`() {
        assertEquals(
            "Top of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = true, canScrollAwayFromEdge = false),
        )
        assertEquals(
            "Bottom of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = true, canScrollAwayFromEdge = false),
        )
    }

    @Test
    fun `a jump with nowhere to go says so instead of staying silent`() {
        assertEquals(
            "Already at the top of the page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = false, canScrollAwayFromEdge = true),
        )
        assertEquals(
            "Already at the bottom of the page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = false, canScrollAwayFromEdge = true),
        )
    }

    @Test
    fun `a page that fits the screen is its own answer for both keys`() {
        assertEquals(
            "The whole page is already showing",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = false, canScrollAwayFromEdge = false),
        )
        assertEquals(
            "The whole page is already showing",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = false, canScrollAwayFromEdge = false),
        )
    }

    @Test
    fun testNestedContainerJumpedAnnouncesLandingEdgeWithoutOuterScroll() {
        val webView = TestJumpWebView(context).apply { settings.javaScriptEnabled = true }
        val announcements = mutableListOf<String>()
        val controller = BrowserPageJumpController(webView, announcements::add)
        controller.onPageFinished()
        RecordingShadowWebView.deferCallbacks = true

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.TOP))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        val topEntry = RecordingShadowWebView.pendingCallbacks.removeAt(0)
        assertEquals(BrowserPageJumpController.buildJumpScript(BrowserPageJump.Edge.TOP), topEntry.first)
        topEntry.second.onReceiveValue("\"jumped\"")
        assertEquals(listOf("Top of page"), announcements)
        assertEquals(0, webView.pageUpCalls)
        assertEquals(0, webView.pageDownCalls)

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.BOTTOM))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        val bottomEntry = RecordingShadowWebView.pendingCallbacks.removeAt(0)
        assertEquals(BrowserPageJumpController.buildJumpScript(BrowserPageJump.Edge.BOTTOM), bottomEntry.first)
        bottomEntry.second.onReceiveValue("\"jumped\"")
        assertEquals(listOf("Top of page", "Bottom of page"), announcements)
        assertEquals(0, webView.pageUpCalls)
        assertEquals(0, webView.pageDownCalls)
    }

    @Test
    fun testNestedContainerAlreadyAtEdgeAnnouncesEdgeWhenOuterCannotScroll() {
        val webView =
            TestJumpWebView(context).apply {
                settings.javaScriptEnabled = true
                canScrollUp = false
                canScrollDown = false
            }
        val announcements = mutableListOf<String>()
        val controller = BrowserPageJumpController(webView, announcements::add)
        controller.onPageFinished()
        RecordingShadowWebView.deferCallbacks = true

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.TOP))
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"already_at_edge\"")
        assertEquals(listOf("Already at the top of the page"), announcements)
        assertEquals(0, webView.pageUpCalls)

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.BOTTOM))
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"already_at_edge\"")
        assertEquals(
            listOf("Already at the top of the page", "Already at the bottom of the page"),
            announcements,
        )
        assertEquals(0, webView.pageDownCalls)
    }

    @Test
    fun testNestedContainerAlreadyAtEdgeFallsBackToOuterWebViewWhenOuterCanScroll() {
        val webView =
            TestJumpWebView(context).apply {
                settings.javaScriptEnabled = true
                canScrollUp = true
                canScrollDown = true
            }
        val announcements = mutableListOf<String>()
        val controller = BrowserPageJumpController(webView, announcements::add)
        controller.onPageFinished()
        RecordingShadowWebView.deferCallbacks = true

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.TOP))
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"already_at_edge\"")
        assertEquals(1, webView.pageUpCalls)
        assertEquals(listOf("Top of page"), announcements)

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.BOTTOM))
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"already_at_edge\"")
        assertEquals(1, webView.pageDownCalls)
        assertEquals(listOf("Top of page", "Bottom of page"), announcements)
    }

    @Test
    fun testNestedContainerFallbackUsesOuterWebViewChecksAndAnnouncements() {
        val webView =
            TestJumpWebView(context).apply {
                settings.javaScriptEnabled = true
                canScrollUp = false
                canScrollDown = true
            }
        val announcements = mutableListOf<String>()
        val controller = BrowserPageJumpController(webView, announcements::add)
        controller.onPageFinished()
        RecordingShadowWebView.deferCallbacks = true

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.BOTTOM))
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"fallback\"")
        assertEquals(1, webView.pageDownCalls)
        assertEquals(listOf("Bottom of page"), announcements)

        webView.canScrollDown = false
        assertTrue(controller.jumpTo(BrowserPageJump.Edge.TOP))
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"fallback\"")
        assertEquals(0, webView.pageUpCalls)
        assertEquals(listOf("Bottom of page", "The whole page is already showing"), announcements)
    }

    @Test
    fun testStaleJumpCallbackIsIgnoredAfterPageStarted() {
        val webView =
            TestJumpWebView(context).apply {
                settings.javaScriptEnabled = true
                canScrollDown = true
            }
        val announcements = mutableListOf<String>()
        val controller = BrowserPageJumpController(webView, announcements::add)
        controller.onPageFinished()
        RecordingShadowWebView.deferCallbacks = true

        assertTrue(controller.jumpTo(BrowserPageJump.Edge.BOTTOM))
        val staleCallback = RecordingShadowWebView.pendingCallbacks.removeAt(0).second

        controller.onPageStarted()
        staleCallback.onReceiveValue("\"jumped\"")
        assertTrue(announcements.isEmpty())
        assertEquals(0, webView.pageDownCalls)

        // While loading (domReady == false), jumpTo bypasses evaluateJavascript and uses outer fallback
        assertTrue(controller.jumpTo(BrowserPageJump.Edge.BOTTOM))
        assertTrue(RecordingShadowWebView.pendingCallbacks.isEmpty())
        assertEquals(1, webView.pageDownCalls)
        assertEquals(listOf("Bottom of page"), announcements)
    }

    @Test
    fun testKeysZeroAndPoundRouteThroughBrowserActivityLifecycleHooks() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        val webView = container.getChildAt(0) as WebView
        webView.settings.javaScriptEnabled = true
        webView.webViewClient.onPageFinished(webView, "https://spa.example/")
        RecordingShadowWebView.pendingCallbacks.clear()
        RecordingShadowWebView.deferCallbacks = true

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        assertEquals(
            BrowserPageJumpController.buildJumpScript(BrowserPageJump.Edge.TOP),
            RecordingShadowWebView.pendingCallbacks.removeAt(0).first,
        )

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        assertEquals(
            BrowserPageJumpController.buildJumpScript(BrowserPageJump.Edge.BOTTOM),
            RecordingShadowWebView.pendingCallbacks.removeAt(0).first,
        )

        // Starting a new navigation resets domReady so 0/# fall back without evaluating JS
        webView.webViewClient.onPageStarted(webView, "https://next.example/", null)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(RecordingShadowWebView.pendingCallbacks.isEmpty())

        activityController.pause().stop().destroy()
    }

    private class TestJumpWebView(context: Context) : WebView(context) {
        var canScrollUp: Boolean = false
        var canScrollDown: Boolean = false
        var pageUpCalls: Int = 0
        var pageDownCalls: Int = 0

        override fun canScrollVertically(direction: Int): Boolean = if (direction < 0) canScrollUp else canScrollDown

        override fun pageUp(top: Boolean): Boolean {
            if (top) pageUpCalls++
            return canScrollUp
        }

        override fun pageDown(bottom: Boolean): Boolean {
            if (bottom) pageDownCalls++
            return canScrollDown
        }
    }
}
