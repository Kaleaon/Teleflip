package com.teleflip.app.browser

import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class BrowserSpatialSteppingTest {
    @Before
    fun setUp() {
        RecordingShadowWebView.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        BrowserStorage.setJavaScriptEnabled(ApplicationProvider.getApplicationContext(), true)
    }

    @Test
    fun testScrollModePageFinishSkipsIndexerAndStarLazilyInstallsAndHighlightsZero() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextCollectCount = 5
        webView.webViewClient.onPageFinished(webView, "https://example.com/article")

        // Regression guard: default SCROLL mode page load must not install or collect
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip =") })
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.collect()") })
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertEquals(0, activity.controller.linkCount)

        // Pressing * lazily installs, collects, enters LINK_JUMP, and highlights index 0
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip =") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(0)"))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)
        assertEquals(0, activity.controller.currentIndex)
        assertEquals("Open", tvCenter.text.toString())

        activityController.destroy()
    }

    @Test
    fun testLinkJumpPageFinishReindexesPreservesModeAndHighlightsZero() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)

        // Enter LINK_JUMP mode
        RecordingShadowWebView.nextCollectCount = 4
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)

        // Navigating to a new page while in LINK_JUMP re-indexes and preserves LINK_JUMP
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextCollectCount = 3
        webView.webViewClient.onPageFinished(webView, "https://example.com/page2")
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip =") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(0)"))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)
        assertEquals(3, activity.controller.linkCount)
        assertEquals(0, activity.controller.currentIndex)

        // Navigating to a link-free page returns to SCROLL without highlighting
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextCollectCount = 0
        webView.webViewClient.onPageFinished(webView, "https://example.com/empty")
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.highlight(") })
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)

        activityController.destroy()
    }

    @Test
    fun testDpadInLinkJumpCallsJsStepSpatialWithoutRectsOrHighlightIpc() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        RecordingShadowWebView.nextCollectCount = 6
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(0, activity.controller.currentIndex)

        // Press DPAD_DOWN -> single stepSpatial call, zero rects(), zero separate highlight()
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "3"
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(1, RecordingShadowWebView.evaluatedScripts.size)
        assertTrue(RecordingShadowWebView.evaluatedScripts[0].contains("window.__teleflip.stepSpatial(0, 'DOWN')"))
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.rects()") })
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.highlight(") })
        assertEquals(3, activity.controller.currentIndex)

        // Press DPAD_RIGHT when no element lies right -> JS returns same index (3), stays silent, zero highlight()
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "3"
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(1, RecordingShadowWebView.evaluatedScripts.size)
        assertTrue(RecordingShadowWebView.evaluatedScripts[0].contains("window.__teleflip.stepSpatial(3, 'RIGHT')"))
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.highlight(") })
        assertEquals(3, activity.controller.currentIndex)

        activityController.destroy()
    }

    @Test
    fun testDpadInLinkJumpFallsBackToDomOrderWhenStepSpatialFails() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        RecordingShadowWebView.nextCollectCount = 4
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(0, activity.controller.currentIndex)

        // JS returns -1 on DPAD_DOWN -> falls back to nextLink() (index 1) + highlight(1)
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "-1"
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(1, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(1)"))

        // JS returns non-integer ("null") on DPAD_UP -> falls back to previousLink() (index 0) + highlight(0)
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "null"
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(0, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(0)"))

        activityController.destroy()
    }

    @Test
    fun testReaderModeRunsScriptWithoutRedundantCollectAndResetsLinkCount() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        // Populate linkCount via LINK_JUMP then return to SCROLL
        RecordingShadowWebView.nextCollectCount = 5
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        RecordingShadowWebView.evaluatedScripts.clear()

        // Press 5 -> enables reader mode without calling window.__teleflip.collect()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("document.body.innerHTML") })
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.collect()") })
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertEquals(0, activity.controller.linkCount)

        activityController.destroy()
    }

    private fun focusWebViewContainer(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        return container.getChildAt(0) as WebView
    }
}
