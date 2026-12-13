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
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
class BrowserActivityLightModeTest {
    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        BrowserStorage.setJavaScriptEnabled(ApplicationProvider.getApplicationContext(), false)
    }

    @Test
    fun testStarTogglesNativeFocusAndSoftkeyLabelInLightMode() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertFalse(webView.settings.javaScriptEnabled)
        assertEquals("", tvCenter.text.toString())

        // Press * -> enters NATIVE_FOCUS mode and shows "Open" on Center softkey
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("Open", tvCenter.text.toString())

        // Page finish in light mode keeps NATIVE_FOCUS active and "Open" on Center softkey
        webView.webViewClient.onPageFinished(webView, "https://example.test/next")
        assertEquals("Open", tvCenter.text.toString())

        // Press * again -> returns to SCROLL mode and clears Center softkey
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("", tvCenter.text.toString())

        controller.destroy()
    }

    @Test
    fun testDpadPassesThroughInNativeFocusModeInsteadOfScrolling() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)

        // In SCROLL mode, DPAD_DOWN is consumed and scrolls the WebView
        val scrollBefore = webView.scrollY
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(webView.scrollY > scrollBefore)

        // Enter NATIVE_FOCUS mode via *
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        val scrollInNativeFocus = webView.scrollY

        // D-pad directional keys are not consumed for scrolling in NATIVE_FOCUS mode
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(scrollInNativeFocus, webView.scrollY)

        controller.destroy()
    }

    @Test
    fun testOpenSoftkeyHandlesCenterKeyAndTouchTapWithoutRecursion() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Enter NATIVE_FOCUS mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("Open", tvCenter.text.toString())

        // Physical Center key is consumed by SoftkeyManager without recursing
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))

        // Touch tap on "Open" softkey invokes the same Center handler
        assertTrue(tvCenter.performClick())

        controller.destroy()
    }

    @Test
    fun testActivateLinkDispatchesCenterKeyDownAndUpToWebView() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dispatched = mutableListOf<Pair<Int, Int>>()
        val recordingWebView =
            object : WebView(context) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    dispatched.add(event.action to event.keyCode)
                    return true
                }
            }
        val lightModeController = BrowserLightModeController(recordingWebView, context, {})

        var jsClicks = 0
        lightModeController.activateLink(BrowserMode.NATIVE_FOCUS) { jsClicks++ }
        assertEquals(
            listOf(
                KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.ACTION_UP to KeyEvent.KEYCODE_DPAD_CENTER,
            ),
            dispatched,
        )
        assertEquals(0, jsClicks)

        // LINK_JUMP mode delegates to the JS link clicker without dispatching DPAD_CENTER
        dispatched.clear()
        lightModeController.activateLink(BrowserMode.LINK_JUMP) { jsClicks++ }
        assertTrue(dispatched.isEmpty())
        assertEquals(1, jsClicks)
    }

    @Test
    fun testTogglingLightModeOffResetsNativeFocusToScroll() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Enter NATIVE_FOCUS mode in light mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("Open", tvCenter.text.toString())

        // Press 7 -> leaves light mode, re-enables JS, and resets NATIVE_FOCUS back to SCROLL
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)))
        assertTrue(webView.settings.javaScriptEnabled)
        assertEquals("", tvCenter.text.toString())

        // DPAD_DOWN is consumed for scrolling again in SCROLL mode
        val scrollBefore = webView.scrollY
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(webView.scrollY > scrollBefore)

        controller.destroy()
    }

    private fun focusWebViewContainer(activity: BrowserActivity): WebView {
        // Move focus away from addressBar (ShadowWebView stubs WebView.requestFocus in Robolectric)
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        return container.getChildAt(0) as WebView
    }
}
