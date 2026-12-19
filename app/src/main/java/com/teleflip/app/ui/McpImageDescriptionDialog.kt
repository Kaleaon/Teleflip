package com.teleflip.app.ui

import android.content.Context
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
    description: String,
    onReadAloud: (text: String, onDone: () -> Unit, onError: (String) -> Unit) -> Unit,
    onStopReading: () -> Unit,
) : McpReadAloudResultDialog(
        context = context,
        layoutResId = R.layout.dialog_mcp_image_description,
        bodyTextViewId = R.id.tv_mcp_image_description,
        scrollViewId = R.id.scroll_mcp_image_description,
        bodyText = description,
        onReadAloud = onReadAloud,
        onStopReading = onStopReading,
    )
