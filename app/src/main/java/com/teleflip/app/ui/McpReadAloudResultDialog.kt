package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes

/**
 * Shared base dialog for MCP text results (image description, translation,
 * summary) shown as large scrollable text with read-aloud softkey controls.
 *
 * LSK reads [bodyText] aloud through [onReadAloud] and toggles to Stop while
 * speaking. RSK / back dismisses and stops any reading in progress through
 * [onStopReading]. Subclasses can override [onBindExtraViews] to populate
 * layout-specific views before the body text is bound.
 */
abstract class McpReadAloudResultDialog(
    context: Context,
    @LayoutRes private val layoutResId: Int,
    @IdRes private val bodyTextViewId: Int,
    @IdRes private val scrollViewId: Int,
    private val bodyText: String,
    private val onReadAloud: (text: String, onDone: () -> Unit, onError: (String) -> Unit) -> Unit,
    private val onStopReading: () -> Unit,
) : BaseDialog(context) {
    private var readingAloud = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(layoutResId)
        setupDismissKeys()
        onBindExtraViews()

        val tvBody = findViewById<TextView>(bodyTextViewId)
        tvBody?.text = bodyText
        tvBody?.announceForAccessibility(bodyText)
        findViewById<ScrollView>(scrollViewId)?.let {
            registerDpadScroll(it, requestInitialFocus = true)
        }
        updateSoftkeys()
    }

    protected open fun onBindExtraViews() = Unit

    private fun startReading() {
        readingAloud = true
        updateSoftkeys()
        onReadAloud(bodyText, ::onReadingFinished, { onReadingFinished() })
    }

    private fun onReadingFinished() {
        readingAloud = false
        updateSoftkeys()
    }

    private fun stopReading() {
        onStopReading()
        onReadingFinished()
    }

    private fun updateSoftkeys() {
        setupSoftkeys(
            left = if (readingAloud) "Stop" else "Read aloud",
            center = "",
            right = "Back",
            onLeft = { if (readingAloud) stopReading() else startReading() },
            onCenter = null,
            onRight = { dismiss() },
        )
    }

    override fun dismiss() {
        onStopReading()
        super.dismiss()
    }

    override fun onBackPressed() {
        dismiss()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (isBackOrRightSoftKey(keyCode)) {
            dismiss()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
