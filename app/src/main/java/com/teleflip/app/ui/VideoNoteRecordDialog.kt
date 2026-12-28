// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.media.VideoNoteRecording
import com.teleflip.app.media.VideoNoteSpec
import org.drinkless.tdlib.TdApi

/**
 * Round video note record/send dialog (parity queue A3, step 3).
 *
 * D-pad only, like everything on the flip phone: Center starts
 * recording, Center again stops and sends, Right soft key / Back
 * cancels (the file is deleted). Recording auto-stops and sends
 * at the one-minute cap. The caller must already hold CAMERA +
 * RECORD_AUDIO ([VideoNoteRecorder.hasPermissions]); this dialog
 * only records and hands the finished note to [onSend].
 */
class VideoNoteRecordDialog(
    context: Context,
    private val chatTitle: String,
    private val onSend: (VideoNoteRecording) -> Unit,
    private val onStatus: (String, Boolean) -> Unit,
    private val onChatAction: (TdApi.ChatAction) -> Unit = {},
    private val canSendViewOnce: Boolean = false,
    private val onSendViewOnce: ((VideoNoteRecording) -> Unit)? = null,
) : BaseDialog(context) {
    internal enum class RecordingState {
        IDLE,
        STARTING,
        RECORDING,
        STOPPING,
        FINISHED,
    }

    private val recorder = VideoNoteRecorder(context)
    private lateinit var statusLabel: TextView
    private lateinit var timerLabel: TextView
    private var previewSurfaceView: SurfaceView? = null
    private var surfaceHolder: SurfaceHolder? = null
    private var surfaceCallback: SurfaceHolder.Callback? = null
    internal var state: RecordingState = RecordingState.IDLE
        private set
    private var recordingActionActive = false
    internal var isViewOnce: Boolean = false
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_video_note_record)
        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        findViewById<TextView>(R.id.tv_video_note_title)?.let { it.text = it.context.getString(R.string.ui_videonoterecorddialog_video_note_to, chatTitle) }
        val preview = findViewById<SurfaceView>(R.id.sv_video_note_preview)
        previewSurfaceView = preview
        val callback =
            object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    surfaceHolder = holder
                }

                override fun surfaceChanged(
                    holder: SurfaceHolder,
                    format: Int,
                    width: Int,
                    height: Int,
                ) {
                    surfaceHolder = holder
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    surfaceHolder = null
                    if (state == RecordingState.STARTING || state == RecordingState.RECORDING || recorder.isRecording()) {
                        cancelAndClose()
                    }
                }
            }
        surfaceCallback = callback
        preview.holder.addCallback(callback)
        timerLabel = findViewById(R.id.tv_video_note_timer)
        timerLabel.text = timerText(0)
        statusLabel = findViewById(R.id.tv_video_note_status)
        statusLabel.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        statusLabel.text = idleStatusText()
        updateSoftkeys(recording = false)
        setCanceledOnTouchOutside(false)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_CALL &&
            (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP)
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun handleBackPress() {
        cancelAndClose()
    }

    override fun onStop() {
        teardownResources()
        super.onStop()
    }

    override fun dismiss() {
        teardownResources()
        super.dismiss()
    }

    private fun teardownResources() {
        detachSurfaceCallback()
        if (state != RecordingState.FINISHED && (isSessionActive() || recorder.isRecording())) {
            state = RecordingState.FINISHED
            recorder.cancelRecording()
        }
        cancelRecordingActionIfNeeded()
    }

    private fun detachSurfaceCallback() {
        val callback = surfaceCallback
        if (callback != null) {
            surfaceCallback = null
            previewSurfaceView?.holder?.removeCallback(callback)
        }
        surfaceHolder = null
    }

    private fun isSessionActive(): Boolean =
        state == RecordingState.STARTING ||
            state == RecordingState.RECORDING ||
            state == RecordingState.STOPPING

    private fun cancelRecordingActionIfNeeded() {
        if (recordingActionActive) {
            recordingActionActive = false
            onChatAction(TdApi.ChatActionCancel())
        }
    }

    private fun onCenterPressed() {
        when (state) {
            RecordingState.IDLE -> startRecording()
            RecordingState.RECORDING -> stopRecording()
            RecordingState.STARTING,
            RecordingState.STOPPING,
            RecordingState.FINISHED,
            -> Unit
        }
    }

    private fun startRecording() {
        val surface = surfaceHolder?.surface
        if (surface == null || !surface.isValid) {
            onStatus("Camera is still starting — try again in a moment", true)
            return
        }
        state = RecordingState.STARTING
        recorder.startRecording(
            preview = surface,
            onTick = { elapsedMs ->
                if (state == RecordingState.RECORDING) {
                    timerLabel.text = timerText(elapsedMs)
                    if (recordingActionActive) {
                        onChatAction(TdApi.ChatActionRecordingVideoNote())
                    }
                }
            },
            onAutoStop = { recording -> finishWith(recording) },
            onStarted = { started -> handleStartResult(started) },
        )
    }

    private fun handleStartResult(started: Boolean) {
        if (state != RecordingState.STARTING) return
        if (!started) {
            state = RecordingState.FINISHED
            onStatus("Could not start the camera — it may be busy, missing, or offer no square video size", true)
            dismiss()
            return
        }
        state = RecordingState.RECORDING
        recordingActionActive = true
        onChatAction(TdApi.ChatActionRecordingVideoNote())
        statusLabel.text = recordingStatusText()
        updateSoftkeys(recording = true)
        statusLabel.contentDescription = "Video note recording started"
    }

    private fun stopRecording() {
        state = RecordingState.STOPPING
        recorder.stopRecording { recording ->
            finishWith(recording)
        }
    }

    private fun toggleViewOnce() {
        isViewOnce = !isViewOnce
        val isRecording = state == RecordingState.RECORDING || recorder.isRecording()
        statusLabel.text = if (isRecording) recordingStatusText() else idleStatusText()
        updateSoftkeys(recording = isRecording)
        statusLabel.contentDescription = if (isViewOnce) "View once enabled" else "View once disabled"
    }

    private fun updateSoftkeys(recording: Boolean) {
        val leftLabel =
            if (canSendViewOnce) {
                if (isViewOnce) "1x ON" else "1x OFF"
            } else {
                ""
            }
        setupSoftkeys(
            left = leftLabel,
            center = if (recording) "Send" else "Record",
            right = "Cancel",
            onLeft = if (canSendViewOnce) ({ toggleViewOnce() }) else null,
            onCenter = { onCenterPressed() },
            onRight = { cancelAndClose() },
        )
    }

    private fun idleStatusText(): String =
        if (canSendViewOnce) {
            val mode = if (isViewOnce) "1x View Once ON" else "1x View Once OFF"
            "Center: start • LSK: $mode • RSK: cancel"
        } else {
            "Center: start recording • RSK: cancel"
        }

    private fun recordingStatusText(): String =
        if (canSendViewOnce && isViewOnce) {
            "Recording (1x View Once)… Center: stop & send • RSK: cancel"
        } else {
            "Recording… Center: stop & send • RSK: cancel"
        }

    private fun finishWith(recording: VideoNoteRecording?) {
        if (state == RecordingState.FINISHED) return
        state = RecordingState.FINISHED
        detachSurfaceCallback()
        cancelRecordingActionIfNeeded()
        dismiss()
        if (recording != null) {
            if (canSendViewOnce && isViewOnce && onSendViewOnce != null) {
                onSendViewOnce.invoke(recording)
            } else {
                onSend(recording)
            }
        } else {
            onStatus("Recording was too short or empty", true)
        }
    }

    private fun cancelAndClose() {
        if (state == RecordingState.FINISHED) return
        val shouldCancel = isSessionActive() || recorder.isRecording()
        state = RecordingState.FINISHED
        detachSurfaceCallback()
        if (shouldCancel) recorder.cancelRecording()
        cancelRecordingActionIfNeeded()
        dismiss()
        onStatus("Video note discarded", false)
    }

    private fun timerText(elapsedMs: Long): String = "${VideoNoteSpec.elapsedLabel(elapsedMs)} / 1:00 (${VideoNoteSpec.remainingSeconds(elapsedMs)}s left)"
}
