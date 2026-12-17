package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.LabeledInputView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class BrowserActivityKeyGuardTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        RecordingShadowWebView.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        ShadowDialog.reset()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        BrowserStorage.setJavaScriptEnabled(context, true)
    }

    private fun down(
        keyCode: Int,
        repeatCount: Int = 0,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount)

    private fun up(keyCode: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0)

    private fun focusWebViewContainer(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        return container.getChildAt(0) as WebView
    }

    @Test
    fun softLeftRepeatOpensSingleMenuAndCallInScrollModeIsSwallowed() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()

        // Holding Soft Left (KEYCODE_MENU) opens only one OptionsMenuDialog and swallows repeat + UP
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_MENU, 0)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_MENU, 1)))
        assertTrue(activity.dispatchKeyEvent(up(KeyEvent.KEYCODE_MENU)))
        ShadowLooper.idleMainLooper()
        assertEquals(1, ShadowDialog.getShownDialogs().size)
        ShadowDialog.getLatestDialog()?.dismiss()

        // Pressing Call in scroll mode (onCenter == null) is swallowed on DOWN, repeat, and UP
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_CALL, 0)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_CALL, 1)))
        assertTrue(activity.dispatchKeyEvent(up(KeyEvent.KEYCODE_CALL)))
        assertFalse(activity.isFinishing)

        controller.pause().stop().destroy()
    }

    @Test
    fun browserOwnedKeysAndAddressBarShortcutsSwallowRepeatsAndActionUp() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        focusWebViewContainer(activity)
        RecordingShadowWebView.evaluatedScripts.clear()

        // Toggle, zoom, find, and edge-jump keys swallow repeats and ACTION_UP
        val nonRepeatingKeys =
            listOf(
                KeyEvent.KEYCODE_STAR,
                KeyEvent.KEYCODE_1,
                KeyEvent.KEYCODE_3,
                KeyEvent.KEYCODE_4,
                KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_6,
                KeyEvent.KEYCODE_7,
                KeyEvent.KEYCODE_9,
                KeyEvent.KEYCODE_0,
                KeyEvent.KEYCODE_POUND,
            )
        for (code in nonRepeatingKeys) {
            assertTrue("Expected repeat swallowed for $code", activity.dispatchKeyEvent(down(code, 1)))
            assertTrue("Expected UP swallowed for $code", activity.dispatchKeyEvent(up(code)))
        }
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertTrue(RecordingShadowWebView.evaluatedScripts.isEmpty())

        // Address bar shortcuts swallow repeats and ACTION_UP
        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        addressBar.requestFocus()
        assertTrue(addressBar.editText.hasFocus())

        for (code in listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
            assertTrue("Expected address bar repeat swallowed for $code", activity.dispatchKeyEvent(down(code, 1)))
            assertTrue("Expected address bar UP swallowed for $code", activity.dispatchKeyEvent(up(code)))
        }
        assertTrue(addressBar.editText.hasFocus())

        // Soft Right vendor keycode 61 repeat and UP do not leave address bar; initial DOWN does
        assertTrue(activity.dispatchKeyEvent(down(61, 1)))
        assertTrue(activity.dispatchKeyEvent(up(61)))
        assertTrue(addressBar.editText.hasFocus())

        controller.pause().stop().destroy()
    }

    @Test
    fun scrollModeRepeatsScrollWebViewForDpadAndKeys2And8() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)

        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_DOWN, 1)))
        val afterDpadDown = webView.scrollY
        assertTrue(afterDpadDown > 0)

        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_8, 1)))
        val afterKey8 = webView.scrollY
        assertTrue(afterKey8 > afterDpadDown)

        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 1)))
        val afterDpadUp = webView.scrollY
        assertTrue(afterDpadUp < afterKey8)

        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_2, 1)))
        assertTrue(webView.scrollY < afterDpadUp)

        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        val afterRight = webView.scrollX
        assertTrue(afterRight > 0)

        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_LEFT, 1)))
        assertTrue(webView.scrollX < afterRight)

        // ACTION_UP for directional and page-scroll keys remains swallowed without scrolling
        val scrollYBeforeUp = webView.scrollY
        val scrollXBeforeUp = webView.scrollX
        for (code in listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_2)) {
            assertTrue(activity.dispatchKeyEvent(up(code)))
        }
        assertEquals(scrollYBeforeUp, webView.scrollY)
        assertEquals(scrollXBeforeUp, webView.scrollX)

        controller.pause().stop().destroy()
    }

    @Test
    fun linkJumpModeRepeatsStepLinksForDpadButNotKeys2Or8() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        focusWebViewContainer(activity)

        RecordingShadowWebView.nextCollectCount = 8
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_STAR, 0)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)
        assertEquals(0, activity.controller.currentIndex)

        // Repeated D-pad directions step links in LINK_JUMP mode
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "2"
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_DOWN, 1)))
        assertEquals(2, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.stepSpatial(0, 'DOWN')") })

        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "3"
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        assertEquals(3, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.stepSpatial(2, 'RIGHT')") })

        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "1"
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 1)))
        assertEquals(1, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.stepSpatial(3, 'UP')") })

        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextStepSpatialResult = "0"
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_LEFT, 1)))
        assertEquals(0, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.stepSpatial(1, 'LEFT')") })

        // Held keys 2 and 8 in LINK_JUMP mode do not re-trigger jumpToLink
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_2, 1)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_8, 1)))
        assertEquals(0, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.isEmpty())

        controller.pause().stop().destroy()
    }

    @Test
    fun heldDpadUpAtTopDoesNotFocusAddressBar() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)
        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)

        assertEquals(0, webView.scrollY)
        assertFalse(addressBar.editText.hasFocus())

        // Repeat DPAD_UP at scrollY == 0 must not jump focus to address bar
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 1)))
        assertFalse(addressBar.editText.hasFocus())
        assertEquals(0, webView.scrollY)

        // Initial DPAD_UP at scrollY == 0 focuses address bar
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 0)))
        assertTrue(addressBar.editText.hasFocus())

        controller.pause().stop().destroy()
    }

    @Test
    fun fullscreenVideoSwallowsRepeatsWithoutScrolling() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)

        webView.webChromeClient?.onShowCustomView(View(activity), WebChromeClient.CustomViewCallback { })

        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_DOWN, 1)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_8, 1)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        assertEquals(0, webView.scrollY)
        assertEquals(0, webView.scrollX)

        controller.pause().stop().destroy()
    }
}
