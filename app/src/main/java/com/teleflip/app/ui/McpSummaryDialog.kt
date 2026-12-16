package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.mcp.SummaryResult

/**
 * Message summary (Phase 5e): shows the short summary the
 * `summarize_text` tool returned for a selected message, as large
 * scrollable text.
 *
 * LSK reads it aloud through the same read-aloud source as message
 * read-aloud (server or on-device); the label toggles to Stop while it
 * speaks. RSK / back dismisses and stops any reading in progress. The
 * dialog owns no player: [onReadAloud] starts the read and reports back
 * through its callbacks, [onStopReading] stops it. The summary is shown
 * as the server's words — never as a verified fact — and the dialog
 * invents no metadata about it (no word count, no source length).
 */
class McpSummaryDialog(
    context: Context,
    private val result: SummaryResult,
    private val onReadAloud: (text: String, onDone: () -> Unit, onError: (String) -> Unit) -> Unit,
    private val onStopReading: () -> Unit,
) : BaseDialog(context) {
    private var readingAloud = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_summary)
        setupDismissKeys()

        val tvSummary = findViewById<TextView>(R.id.tv_mcp_summary)
        tvSummary?.text = result.summary
        tvSummary?.announceForAccessibility(result.summary)
        findViewById<ScrollView>(R.id.scroll_mcp_summary)?.let {
            registerDpadScroll(it, requestInitialFocus = true)
        }
        updateSoftkeys()
    }

    private fun startReading() {
        readingAloud = true
        updateSoftkeys()
        onReadAloud(result.summary, ::onReadingFinished, { onReadingFinished() })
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
