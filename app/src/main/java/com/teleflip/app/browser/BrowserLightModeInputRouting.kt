package com.teleflip.app.browser

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import com.teleflip.app.ui.SoftkeyManager

/**
 * Light-mode (`BrowserMode.NATIVE_FOCUS`) input routing and exit helpers,
 * kept outside [BrowserActivity] to respect detekt's `LargeClass` and
 * `TooManyFunctions` thresholds.
 */
object BrowserLightModeInputRouting {
    /**
     * Routes [event] through [softkeyManager] unless [shouldBypassSoftkey]
     * allows `KEYCODE_ENTER` to pass directly to the focused HTML text input.
     */
    fun handleSoftkeyEvent(
        softkeyManager: SoftkeyManager,
        event: KeyEvent,
        mode: BrowserMode,
        nativeTextInputActive: Boolean,
        addressBarFocused: Boolean,
        isFullscreen: Boolean,
    ): Boolean {
        if (shouldBypassSoftkey(event.keyCode, mode, nativeTextInputActive, addressBarFocused, isFullscreen)) {
            return false
        }
        return softkeyManager.handleKeyEvent(event.keyCode, event)
    }

    /**
     * Returns true when [keyCode] should bypass [SoftkeyManager]
     * so `KEYCODE_ENTER` reaches the focused HTML text input directly in
     * [BrowserMode.NATIVE_FOCUS] instead of being converted into `DPAD_CENTER`.
     */
    fun shouldBypassSoftkey(
        keyCode: Int,
        mode: BrowserMode,
        nativeTextInputActive: Boolean,
        addressBarFocused: Boolean,
        isFullscreen: Boolean,
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ENTER) return false
        if (isFullscreen || addressBarFocused) return false
        return mode == BrowserMode.NATIVE_FOCUS && nativeTextInputActive
    }

    /**
     * Blurs any active HTML text control inside [webView], dismisses the IME,
     * clears [BrowserWebView.isNativeTextInputActive], and restores focus to
     * [webView] (or its focusable parent) so the address bar does not steal focus.
     */
    fun blurNativeTextInput(webView: BrowserWebView) {
        val imm = webView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(webView.windowToken, 0)
        val hadFocus = webView.hasFocus()
        webView.clearFocus()
        webView.clearNativeTextInput()
        if (hadFocus && !webView.requestFocus()) {
            (webView.parent as? View)?.takeIf { it.isFocusable }?.requestFocus()
        }
    }

    /**
     * Handles Back while a native HTML text input is active: blurs the input,
     * clears [BrowserWebView.isNativeTextInputActive], and refreshes softkeys.
     * Returns true when Back was consumed to exit text entry.
     */
    fun exitNativeTextInput(
        webView: BrowserWebView,
        onSoftkeysChanged: () -> Unit,
    ): Boolean {
        if (!webView.isNativeTextInputActive) return false
        blurNativeTextInput(webView)
        onSoftkeysChanged()
        return true
    }
}
