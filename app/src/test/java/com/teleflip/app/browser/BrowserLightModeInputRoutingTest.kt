package com.teleflip.app.browser

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class BrowserLightModeInputRoutingTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        RecordingShadowWebView.reset()
    }

    @Test
    fun shouldBypassSoftkeyOnlyForEnterInActiveNativeTextInput() {
        assertTrue(
            BrowserLightModeInputRouting.shouldBypassSoftkey(
                keyCode = KeyEvent.KEYCODE_ENTER,
                mode = BrowserMode.NATIVE_FOCUS,
                nativeTextInputActive = true,
                addressBarFocused = false,
                isFullscreen = false,
            ),
        )

        // DPAD_CENTER is never bypassed (stays handled by SoftkeyManager)
        assertFalse(
            BrowserLightModeInputRouting.shouldBypassSoftkey(
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER,
                mode = BrowserMode.NATIVE_FOCUS,
                nativeTextInputActive = true,
                addressBarFocused = false,
                isFullscreen = false,
            ),
        )

        // Non-input link activation keeps KEYCODE_ENTER routed through SoftkeyManager
        assertFalse(
            BrowserLightModeInputRouting.shouldBypassSoftkey(
                keyCode = KeyEvent.KEYCODE_ENTER,
                mode = BrowserMode.NATIVE_FOCUS,
                nativeTextInputActive = false,
                addressBarFocused = false,
                isFullscreen = false,
            ),
        )

        // Other browser modes never bypass SoftkeyManager
        assertFalse(
            BrowserLightModeInputRouting.shouldBypassSoftkey(
                keyCode = KeyEvent.KEYCODE_ENTER,
                mode = BrowserMode.SCROLL,
                nativeTextInputActive = true,
                addressBarFocused = false,
                isFullscreen = false,
            ),
        )
        assertFalse(
            BrowserLightModeInputRouting.shouldBypassSoftkey(
                keyCode = KeyEvent.KEYCODE_ENTER,
                mode = BrowserMode.LINK_JUMP,
                nativeTextInputActive = true,
                addressBarFocused = false,
                isFullscreen = false,
            ),
        )

        // Address bar focus and fullscreen video keep SoftkeyManager active
        assertFalse(
            BrowserLightModeInputRouting.shouldBypassSoftkey(
                keyCode = KeyEvent.KEYCODE_ENTER,
                mode = BrowserMode.NATIVE_FOCUS,
                nativeTextInputActive = true,
                addressBarFocused = true,
                isFullscreen = false,
            ),
        )
        assertFalse(
            BrowserLightModeInputRouting.shouldBypassSoftkey(
                keyCode = KeyEvent.KEYCODE_ENTER,
                mode = BrowserMode.NATIVE_FOCUS,
                nativeTextInputActive = true,
                addressBarFocused = false,
                isFullscreen = true,
            ),
        )
    }

    @Test
    fun exitNativeTextInputClearsActiveStateAndRefreshesSoftkeys() {
        val webView = BrowserWebView(context)
        var softkeyRefreshes = 0

        // Inactive text input: returns false without refreshing softkeys
        assertFalse(BrowserLightModeInputRouting.exitNativeTextInput(webView) { softkeyRefreshes++ })
        assertTrue(softkeyRefreshes == 0)

        // Active text input: clears state, blurs, and refreshes softkeys
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(webView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)

        assertTrue(BrowserLightModeInputRouting.exitNativeTextInput(webView) { softkeyRefreshes++ })
        assertFalse(webView.isNativeTextInputActive)
        assertTrue(softkeyRefreshes == 1)
    }

    @Test
    fun browserWebViewClearsNativeTextInputOnFocusLossWindowFocusLossAndClearFocus() {
        val webView =
            object : BrowserWebView(context) {
                fun triggerFocusChanged(focused: Boolean) {
                    onFocusChanged(focused, View.FOCUS_DOWN, null)
                }
            }
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(webView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT

        // Clear on clearFocus()
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)
        webView.clearFocus()
        assertFalse(webView.isNativeTextInputActive)

        // Clear on view focus loss (onFocusChanged(false))
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)
        webView.triggerFocusChanged(focused = true)
        assertTrue(webView.isNativeTextInputActive)
        webView.triggerFocusChanged(focused = false)
        assertFalse(webView.isNativeTextInputActive)

        // Clear on window focus loss (onWindowFocusChanged(false))
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)
        webView.onWindowFocusChanged(true)
        assertTrue(webView.isNativeTextInputActive)
        webView.onWindowFocusChanged(false)
        assertFalse(webView.isNativeTextInputActive)
    }
}
