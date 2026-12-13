package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.ui.LabeledInputView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWebView
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class BrowserActivityAddressBarTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun testAddressBarModeBadgeVisibleUpdatesAndFocusLossCommitsInput() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()

        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        val webViewContainer = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals(View.VISIBLE, addressBar.modeView.visibility)
        assertEquals("[#] abc", addressBar.modeView.text.toString())

        addressBar.requestFocus()
        assertTrue(addressBar.editText.hasFocus())
        assertEquals("Go", tvCenter.text.toString())

        // Press # -> switches from lowercase to uppercase mode and updates badge
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] ABC", addressBar.modeView.text.toString())

        // Type 'A' via KEYCODE_2, lose focus to WebView, refocus, and type KEYCODE_2 again.
        // Because focus loss committed 'A', next KEYCODE_2 must append 'A' -> "AA" (not cycle to 'B').
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("A", addressBar.editText.text.toString())

        // Move focus away from addressBar (ShadowWebView stubs WebView.requestFocus in Robolectric)
        webViewContainer.isFocusable = true
        webViewContainer.isFocusableInTouchMode = true
        webViewContainer.requestFocus()
        assertTrue(webViewContainer.hasFocus())
        assertEquals("", tvCenter.text.toString())

        addressBar.requestFocus()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("AA", addressBar.editText.text.toString())

        controller.pause().stop().destroy()
    }

    @Test
    fun testAddressBarClearSoftkeyOnNonEmptyAndMenuOnEmpty() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()

        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)

        addressBar.requestFocus()
        assertTrue(addressBar.editText.hasFocus())
        assertEquals("Menu", tvLeft.text.toString())

        // Typing text switches Left Softkey to Clear
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("a", addressBar.text)
        assertEquals("Clear", tvLeft.text.toString())

        // Clicking Clear commits pending input, clears text, and reverts Left Softkey to Menu
        tvLeft.performClick()
        assertEquals("", addressBar.text)
        assertEquals("Menu", tvLeft.text.toString())

        // Delayed commit runnable must not re-insert text into the cleared field
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals("", addressBar.text)

        // Immediate typing after Clear starts a fresh character (not cycling to 'b')
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("a", addressBar.text)
        assertEquals("Clear", tvLeft.text.toString())

        // Deleting last character with KEYCODE_DEL restores Menu softkey
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)))
        assertEquals("", addressBar.text)
        assertEquals("Menu", tvLeft.text.toString())

        // Clicking Left Softkey while empty opens the browser menu
        tvLeft.performClick()
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog != null && dialog.isShowing)
        dialog?.dismiss()

        controller.pause().stop().destroy()
    }

    @Test
    fun testClearSoftkeyCommitsPendingInputImmediately() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()

        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val engineField = BrowserActivity::class.java.getDeclaredField("inputEngine").apply { isAccessible = true }
        val engine = engineField.get(activity) as KeypadInputEngine

        addressBar.requestFocus()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(engine.hasPendingInput)

        tvLeft.performClick()
        assertFalse(engine.hasPendingInput)
        assertEquals("", addressBar.text)

        controller.pause().stop().destroy()
    }

    @Test
    fun testReadTimeoutMsLoadsValidLegacyAndFallbackValues() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)

        // Default when unset
        assertEquals(500L, KeypadInputEngine.readTimeoutMs(context))

        // Valid Long values
        prefs.edit().putLong("keypad_timeout_ms", 300L).commit()
        assertEquals(300L, KeypadInputEngine.readTimeoutMs(context))

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        assertEquals(900L, KeypadInputEngine.readTimeoutMs(context))

        // Invalid Long value falls back to 500L
        prefs.edit().putLong("keypad_timeout_ms", 750L).commit()
        assertEquals(500L, KeypadInputEngine.readTimeoutMs(context))

        // Legacy Int value
        prefs.edit().remove("keypad_timeout_ms").putInt("keypad_timeout_ms", 300).commit()
        assertEquals(300L, KeypadInputEngine.readTimeoutMs(context))

        // Corrupt String value falls back to 500L without throwing
        prefs.edit().remove("keypad_timeout_ms").putString("keypad_timeout_ms", "invalid").commit()
        assertEquals(500L, KeypadInputEngine.readTimeoutMs(context))
    }

    @Test
    fun testAddressBarLoadsSavedTimeoutAndRefreshesOnResume() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        prefs.edit().putLong("keypad_timeout_ms", 300L).commit()

        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val engineField = BrowserActivity::class.java.getDeclaredField("inputEngine").apply { isAccessible = true }
        val engine = engineField.get(activity) as KeypadInputEngine

        assertEquals(300L, engine.timeoutMs)

        // Simulate user changing timeout in Settings and returning to BrowserActivity
        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        controller.pause().resume()
        assertEquals(900L, engine.timeoutMs)

        // Invalid value falls back to 500L on resume
        prefs.edit().putLong("keypad_timeout_ms", 1234L).commit()
        controller.pause().resume()
        assertEquals(500L, engine.timeoutMs)

        controller.pause().stop().destroy()
    }
}
