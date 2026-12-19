package com.teleflip.app.browser

import android.content.Context
import android.graphics.Rect
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView

/**
 * Lightweight [WebView] subclass that tracks whether a native text control
 * currently has an active [InputConnection] so [BrowserActivity] can release
 * keypad shortcuts while typing in HTML text inputs in light mode.
 */
open class BrowserWebView(
    context: Context,
) : WebView(context) {
    var isNativeTextInputActive: Boolean = false
        private set

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs)
        isNativeTextInputActive = connection != null && outAttrs.inputType != InputType.TYPE_NULL
        return connection
    }

    override fun onFocusChanged(
        focused: Boolean,
        direction: Int,
        previouslyFocusedRect: Rect?,
    ) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        if (!focused) {
            clearNativeTextInput()
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            clearNativeTextInput()
        }
    }

    override fun clearFocus() {
        super.clearFocus()
        clearNativeTextInput()
    }

    fun clearNativeTextInput() {
        isNativeTextInputActive = false
    }
}
