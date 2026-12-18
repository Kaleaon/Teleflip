package com.teleflip.app.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.webkit.WebView
import android.widget.FrameLayout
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
class BrowserScrollControllerTest {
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
    fun testNestedContainerScrollsWithoutBouncingToAddressBarOrOuterWebView() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        webView.settings.javaScriptEnabled = true
        webView.webViewClient.onPageFinished(webView, "https://spa.example/")
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.pendingCallbacks.clear()
        RecordingShadowWebView.deferCallbacks = true

        // DPAD_DOWN triggers DOM scroll helper; when inner container reports "scrolled", WebView.scrollY stays 0
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        val downCallback = RecordingShadowWebView.pendingCallbacks.removeAt(0).second
        downCallback.onReceiveValue("\"scrolled\"")
        assertEquals(0, webView.scrollY)

        // DPAD_UP while inner container still scrolls -> returns "scrolled", address bar does NOT take focus
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        val upInnerCallback = RecordingShadowWebView.pendingCallbacks.removeAt(0).second
        upInnerCallback.onReceiveValue("\"scrolled\"")
        assertFalse(activity.addressBar.editText.hasFocus())

        // DPAD_UP when inner container and outer WebView are both at top -> focuses address bar
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        val upTopCallback = RecordingShadowWebView.pendingCallbacks.removeAt(0).second
        upTopCallback.onReceiveValue("\"at_top\"")
        assertTrue(activity.addressBar.editText.hasFocus())

        activityController.pause().stop().destroy()
    }

    @Test
    fun testMiniAppSessionNeverFocusesAddressBarOnDpadUpAtTop() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://miniapp.example/")
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            }
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        webView.webViewClient.onPageFinished(webView, "https://miniapp.example/")
        RecordingShadowWebView.pendingCallbacks.clear()
        RecordingShadowWebView.deferCallbacks = true

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        val callback = RecordingShadowWebView.pendingCallbacks.removeAt(0).second
        callback.onReceiveValue("\"at_top\"")
        assertFalse(activity.addressBar.editText.hasFocus())

        activityController.pause().stop().destroy()
    }

    @Test
    fun testNumberKeys2And8DelegateToDomScrollHelperAndFallbackToWebView() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        webView.settings.javaScriptEnabled = true
        webView.webViewClient.onPageFinished(webView, "https://spa.example/")
        RecordingShadowWebView.pendingCallbacks.clear()
        RecordingShadowWebView.deferCallbacks = true

        // Key 8 (page down) -> "fallback" scrolls outer WebView
        val startY = webView.scrollY
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_8)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"fallback\"")
        assertTrue(webView.scrollY > startY)

        // Key 2 (page up) -> "scrolled" keeps outer WebView scrollY unchanged
        val afterDownY = webView.scrollY
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        RecordingShadowWebView.pendingCallbacks.removeAt(0).second.onReceiveValue("\"scrolled\"")
        assertEquals(afterDownY, webView.scrollY)

        activityController.pause().stop().destroy()
    }

    @Test
    fun testHiDpiDensityScalesDomStepsAndUsesWidthForHorizontalMoves() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        webView.settings.javaScriptEnabled = true
        val originalDensity = webView.resources.displayMetrics.density
        webView.resources.displayMetrics.density = 2.0f
        try {
            webView.webViewClient.onPageFinished(webView, "https://spa.example/")
            layoutWebView(webView, width = 360, height = 640)
            assertEquals(360, webView.width)
            assertEquals(640, webView.height)
            RecordingShadowWebView.evaluatedScripts.clear()
            RecordingShadowWebView.pendingCallbacks.clear()
            RecordingShadowWebView.deferCallbacks = true

            // Vertical moves scale height (640 / 2.0 = 320 CSS px)
            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
            assertEquals(BrowserScrollController.buildScrollScript(0, 320), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
            assertEquals(BrowserScrollController.buildScrollScript(0, -320), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            // Horizontal moves use width, not height (360 / 2.0 = 180 CSS px)
            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
            assertEquals(BrowserScrollController.buildScrollScript(180, 0), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
            assertEquals(BrowserScrollController.buildScrollScript(-180, 0), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            // Number keys 8 and 2 use vertical CSS step
            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_8)))
            assertEquals(BrowserScrollController.buildScrollScript(0, 320), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
            assertEquals(BrowserScrollController.buildScrollScript(0, -320), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)
        } finally {
            webView.resources.displayMetrics.density = originalDensity
            activityController.pause().stop().destroy()
        }
    }

    @Test
    fun testNarrowViewportClampsNonZeroCssDeltaToAtLeastOnePixel() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        webView.settings.javaScriptEnabled = true
        val originalDensity = webView.resources.displayMetrics.density
        webView.resources.displayMetrics.density = 3.0f
        try {
            webView.webViewClient.onPageFinished(webView, "https://spa.example/")
            layoutWebView(webView, width = 2, height = 2)
            assertEquals(2, webView.width)
            assertEquals(2, webView.height)
            RecordingShadowWebView.pendingCallbacks.clear()
            RecordingShadowWebView.deferCallbacks = true

            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
            assertEquals(BrowserScrollController.buildScrollScript(0, 1), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
            assertEquals(BrowserScrollController.buildScrollScript(0, -1), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
            assertEquals(BrowserScrollController.buildScrollScript(1, 0), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)

            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
            assertEquals(BrowserScrollController.buildScrollScript(-1, 0), RecordingShadowWebView.pendingCallbacks.removeAt(0).first)
        } finally {
            webView.resources.displayMetrics.density = originalDensity
            activityController.pause().stop().destroy()
        }
    }

    @Test
    fun testFallbackScrollPreservesPhysicalPixelsForVerticalAndHorizontalMoves() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        webView.settings.javaScriptEnabled = true
        val originalDensity = webView.resources.displayMetrics.density
        webView.resources.displayMetrics.density = 2.0f
        try {
            webView.webViewClient.onPageFinished(webView, "https://spa.example/")
            layoutWebView(webView, width = 360, height = 640)
            assertEquals(360, webView.width)
            assertEquals(640, webView.height)
            RecordingShadowWebView.pendingCallbacks.clear()
            RecordingShadowWebView.deferCallbacks = true

            val startY = webView.scrollY
            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
            val downEntry = RecordingShadowWebView.pendingCallbacks.removeAt(0)
            assertEquals(BrowserScrollController.buildScrollScript(0, 320), downEntry.first)
            downEntry.second.onReceiveValue("\"fallback\"")
            assertEquals(startY + 640, webView.scrollY)

            val startX = webView.scrollX
            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
            val rightEntry = RecordingShadowWebView.pendingCallbacks.removeAt(0)
            assertEquals(BrowserScrollController.buildScrollScript(180, 0), rightEntry.first)
            rightEntry.second.onReceiveValue("\"fallback\"")
            assertEquals(startX + 360, webView.scrollX)
        } finally {
            webView.resources.displayMetrics.density = originalDensity
            activityController.pause().stop().destroy()
        }
    }

    private fun layoutWebView(
        webView: WebView,
        width: Int,
        height: Int,
    ) {
        webView.left = 0
        webView.top = 0
        webView.right = width
        webView.bottom = height
    }

    private fun focusWebViewContainer(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        return container.getChildAt(0) as WebView
    }
}
