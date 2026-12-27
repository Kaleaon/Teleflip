package com.teleflip.app.ui

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.DownloadProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal fun resolveDownloadMediaLabel(isVideoMedia: Boolean): String = if (isVideoMedia) "video/GIF" else "photo"

internal fun setMediaButtonsEnabled(
    buttons: List<Button>,
    enabled: Boolean,
) {
    val alpha = if (enabled) 1.0f else 0.5f
    buttons.forEach { button ->
        button.alpha = alpha
        button.isEnabled = enabled
        button.isFocusable = enabled
        if (!enabled) {
            button.isFocusableInTouchMode = false
            if (button.hasFocus()) {
                button.clearFocus()
            }
        }
    }
}

internal class ViewerFlowBindings(
    val messageUpdates: StateFlow<Map<Long, List<MessageModel>>>?,
    val downloadProgress: StateFlow<Map<Int, DownloadProgress>>?,
    val currentMessage: () -> MessageModel,
    val isDownloaded: () -> Boolean,
    val mediaLabelProvider: () -> String,
    val onChatMessagesUpdated: (List<MessageModel>) -> Unit,
    val onDownloadState: (ViewerDownloadState) -> Unit,
)

internal fun observeViewerFlows(
    scope: CoroutineScope,
    bindings: ViewerFlowBindings,
) {
    bindings.messageUpdates?.let { updates ->
        observeViewerMessageUpdates(scope, updates, bindings)
    }
    bindings.downloadProgress?.let { progressFlow ->
        observeViewerDownloadProgress(scope, progressFlow, bindings)
    }
}

private fun observeViewerMessageUpdates(
    scope: CoroutineScope,
    updates: StateFlow<Map<Long, List<MessageModel>>>,
    bindings: ViewerFlowBindings,
) {
    scope.launch {
        var lastChatId: Long? = null
        var lastMessages: List<MessageModel>? = null
        updates.collect { chats ->
            val chatId = bindings.currentMessage().chatId
            val messages = chats[chatId]
            if (lastChatId != chatId || messages !== lastMessages) {
                lastChatId = chatId
                lastMessages = messages
                if (!messages.isNullOrEmpty()) {
                    bindings.onChatMessagesUpdated(messages)
                }
            }
        }
    }
}

private fun observeViewerDownloadProgress(
    scope: CoroutineScope,
    progressFlow: StateFlow<Map<Int, DownloadProgress>>,
    bindings: ViewerFlowBindings,
) {
    scope.launch {
        var lastFileId = 0
        var lastMediaLabel: String? = null
        var lastProgress: DownloadProgress? = null
        var lastState: ViewerDownloadState? = null
        progressFlow.collect { progressMap ->
            val fileId = bindings.currentMessage().mediaFileId
            if (bindings.isDownloaded() || fileId <= 0) {
                lastFileId = 0
                lastMediaLabel = null
                lastProgress = null
                lastState = null
            } else {
                val mediaLabel = bindings.mediaLabelProvider()
                val progress = progressMap[fileId]
                val sameInput = fileId == lastFileId && mediaLabel == lastMediaLabel && progress == lastProgress
                if (!sameInput) {
                    lastFileId = fileId
                    lastMediaLabel = mediaLabel
                    lastProgress = progress
                    val state =
                        MediaViewerDownloadController.resolveForFile(
                            fileId = fileId,
                            progressMap = progressMap,
                            isFileReady = false,
                            mediaLabel = mediaLabel,
                        )
                    if (state != lastState) {
                        lastState = state
                        bindings.onDownloadState(state)
                    }
                }
            }
        }
    }
}

/**
 * Shared view binder for the centered download status card in
 * `MediaViewerDialog` and `ViewOnceMediaDialog`.
 *
 * Keeps both dialogs consistent with the approved dark flip-phone
 * failure/progress card layout and keeps `MediaViewerDialog` under
 * Detekt's function-count ceiling.
 */
internal class MediaViewerDownloadViews(
    private val container: View?,
    private val tvTitle: TextView?,
    private val tvDetail: TextView?,
    private val progressBar: ProgressBar?,
    private val tvBytes: TextView?,
    private val tvPrompt: TextView?,
) {
    companion object {
        fun bindMediaViewer(dialog: Dialog): MediaViewerDownloadViews =
            MediaViewerDownloadViews(
                container = dialog.findViewById(R.id.layout_viewer_download_status),
                tvTitle = dialog.findViewById(R.id.tv_viewer_status),
                tvDetail = dialog.findViewById(R.id.tv_viewer_download_detail),
                progressBar = dialog.findViewById(R.id.pb_viewer_download_progress),
                tvBytes = dialog.findViewById(R.id.tv_viewer_download_bytes),
                tvPrompt = dialog.findViewById(R.id.tv_viewer_download_prompt),
            )
    }

    fun renderDownloadState(
        context: Context,
        state: ViewerDownloadState,
    ) {
        if (state.phase == ViewerDownloadPhase.IDLE) {
            hide()
            return
        }
        container?.visibility = View.VISIBLE
        tvTitle?.visibility = View.VISIBLE
        tvTitle?.text =
            if (state.phase == ViewerDownloadPhase.FAILED) {
                "⚠ ${state.title}"
            } else {
                state.title
            }
        val titleColor =
            if (state.phase == ViewerDownloadPhase.FAILED) {
                resolveThemeColor(context, R.attr.tfTextError)
            } else {
                resolveThemeColor(context, R.attr.tfTextPrimary)
            }
        tvTitle?.setTextColor(titleColor)

        if (state.detail.isNotBlank()) {
            tvDetail?.text = state.detail
            tvDetail?.visibility = View.VISIBLE
        } else {
            tvDetail?.text = ""
            tvDetail?.visibility = View.GONE
        }

        progressBar?.apply {
            visibility = View.VISIBLE
            isIndeterminate = state.isIndeterminate
            max = 100
            if (!state.isIndeterminate) {
                progress = state.progressPercent.coerceIn(0, 100)
            }
            val tintColor =
                if (state.phase == ViewerDownloadPhase.FAILED) {
                    resolveThemeColor(context, R.attr.tfTextError)
                } else {
                    resolveThemeColor(context, R.attr.tfFocusGold)
                }
            progressTintList = ColorStateList.valueOf(tintColor)
            indeterminateTintList = ColorStateList.valueOf(tintColor)
        }

        if (state.byteReadout.isNotBlank()) {
            tvBytes?.text = state.byteReadout
            tvBytes?.visibility = View.VISIBLE
        } else {
            tvBytes?.text = ""
            tvBytes?.visibility = View.GONE
        }

        if (state.prompt.isNotBlank()) {
            tvPrompt?.text = state.prompt
            tvPrompt?.visibility = View.VISIBLE
        } else {
            tvPrompt?.text = ""
            tvPrompt?.visibility = View.GONE
        }
    }

    fun showPlainStatus(
        context: Context,
        text: String,
    ) {
        container?.visibility = View.VISIBLE
        tvTitle?.visibility = View.VISIBLE
        tvTitle?.text = text
        tvTitle?.setTextColor(resolveThemeColor(context, R.attr.tfTextSecondary))
        tvDetail?.visibility = View.GONE
        progressBar?.visibility = View.GONE
        tvBytes?.visibility = View.GONE
        tvPrompt?.visibility = View.GONE
    }

    fun hide() {
        container?.visibility = View.GONE
        tvTitle?.visibility = View.GONE
        tvDetail?.visibility = View.GONE
        progressBar?.visibility = View.GONE
        tvBytes?.visibility = View.GONE
        tvPrompt?.visibility = View.GONE
    }

    private fun resolveThemeColor(
        context: Context,
        attrRes: Int,
    ): Int {
        val typedValue = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, typedValue, true)) {
            typedValue.data
        } else {
            0xFFFFFFFF.toInt()
        }
    }
}
