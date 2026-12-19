package com.teleflip.app.ui

import android.content.Context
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
    result: SummaryResult,
    onReadAloud: (text: String, onDone: () -> Unit, onError: (String) -> Unit) -> Unit,
    onStopReading: () -> Unit,
) : McpReadAloudResultDialog(
        context = context,
        layoutResId = R.layout.dialog_mcp_summary,
        bodyTextViewId = R.id.tv_mcp_summary,
        scrollViewId = R.id.scroll_mcp_summary,
        bodyText = result.summary,
        onReadAloud = onReadAloud,
        onStopReading = onStopReading,
    )
