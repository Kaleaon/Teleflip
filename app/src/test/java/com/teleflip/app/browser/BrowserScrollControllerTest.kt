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

    private fun focusWebViewContainer(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        return container.getChildAt(0) as WebView
    }
}
