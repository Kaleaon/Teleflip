package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R

/**
 * Image description (Phase 5c): shows the description the `describe_image`
 * tool returned for a received photo, as large scrollable text.
 *
 * LSK reads it aloud through the same read-aloud source as message
 * read-aloud (server or on-device); the label toggles to Stop while it
 * speaks. RSK / back dismisses and stops any reading in progress. The
 * dialog owns no player: [onReadAloud] starts the read and reports back
 * through its callbacks, [onStopReading] stops it.
 */
class McpImageDescriptionDialog(
    context: Context,
    private val description: String,
    private val onReadAloud: (text: String, onDone: () -> Unit, onError: (String) -> Unit) -> Unit,
    private val onStopReading: () -> Unit,
) : BaseDialog(context) {
    private var readingAloud = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_image_description)
        setupDismissKeys()

        val tvDescription = findViewById<TextView>(R.id.tv_mcp_image_description)
        tvDescription?.text = description
        tvDescription?.announceForAccessibility(description)
        findViewById<ScrollView>(R.id.scroll_mcp_image_description)?.let {
            registerDpadScroll(it, requestInitialFocus = true)
        }
        updateSoftkeys()
    }

    private fun startReading() {
        readingAloud = true
        updateSoftkeys()
        onReadAloud(description, ::onReadingFinished, { onReadingFinished() })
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
