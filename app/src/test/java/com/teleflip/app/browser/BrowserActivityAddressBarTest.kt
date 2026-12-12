package com.teleflip.app.browser

import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.ui.LabeledInputView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
class BrowserActivityAddressBarTest {
    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
    }

    @Test
    fun testAddressBarModeBadgeVisibleUpdatesAndFocusLossCommitsInput() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()

        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        val webViewContainer = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals(View.VISIBLE, addressBar.modeView.visibility)
        assertEquals("[#] Abc", addressBar.modeView.text.toString())

        addressBar.requestFocus()
        assertTrue(addressBar.editText.hasFocus())
        assertEquals("Go", tvCenter.text.toString())

        // Press # -> switches to lowercase mode and updates badge
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", addressBar.modeView.text.toString())

        // Type 'a' via KEYCODE_2, lose focus to WebView, refocus, and type KEYCODE_2 again.
        // Because focus loss committed 'a', next KEYCODE_2 must append 'a' -> "aa" (not cycle to 'b').
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("a", addressBar.editText.text.toString())

        // Move focus away from addressBar (ShadowWebView stubs WebView.requestFocus in Robolectric)
        webViewContainer.isFocusable = true
        webViewContainer.isFocusableInTouchMode = true
        webViewContainer.requestFocus()
        assertTrue(webViewContainer.hasFocus())
        assertEquals("", tvCenter.text.toString())

        addressBar.requestFocus()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("aa", addressBar.editText.text.toString())

        // Opening browser menu via Left Softkey must also commit any pending character
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        tvLeft.performClick()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("aaa", addressBar.editText.text.toString())

        controller.destroy()
    }
}
