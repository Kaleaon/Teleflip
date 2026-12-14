package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.ui.LabeledInputView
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

@RunWith(AndroidJUnit4::class)
class BrowserActivityKeyGuardTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        ShadowDialog.reset()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun down(
        keyCode: Int,
        repeatCount: Int = 0,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount)

    private fun up(keyCode: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0)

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

        // Browser-owned keys swallow repeats and ACTION_UP
        for (code in listOf(KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_DPAD_DOWN)) {
            assertTrue("Expected repeat swallowed for $code", activity.dispatchKeyEvent(down(code, 1)))
            assertTrue("Expected UP swallowed for $code", activity.dispatchKeyEvent(up(code)))
        }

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
}
