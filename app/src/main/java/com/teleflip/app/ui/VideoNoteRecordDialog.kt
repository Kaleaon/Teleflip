// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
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
    private val recorder = VideoNoteRecorder(context)
    private lateinit var statusLabel: TextView
    private lateinit var timerLabel: TextView
    private var surfaceHolder: SurfaceHolder? = null
    private var finished = false
    private var recordingActionActive = false
    internal var isViewOnce: Boolean = false
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = context.resources.displayMetrics.density
        val padding = (8 * density).toInt()
        val previewSide = (240 * density).toInt()
        val layout =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding, padding, padding)
            }
        layout.addView(
            TextView(context).apply {
                text = "⭕ Video note to $chatTitle"
                textSize = 17f
            },
        )
        val preview = SurfaceView(context)
        preview.holder.addCallback(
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
                    if (recorder.isRecording()) cancelAndClose()
                }
            },
        )
        layout.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, previewSide))
        timerLabel =
            TextView(context).apply {
                text = timerText(0)
                textSize = 20f
            }
        layout.addView(timerLabel)
        statusLabel =
            TextView(context).apply {
                text = idleStatusText()
                textSize = 13f
            }
        layout.addView(statusLabel)
        setContentView(layout)
        setCanceledOnTouchOutside(false)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) {
            return super.dispatchKeyEvent(event)
        }
        val isInitialDown = action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val keyCode = event.keyCode
        return when {
            isCenterKey(keyCode) -> {
                if (isInitialDown) onCenterPressed()
                true
            }
            isBackOrRightSoftKey(keyCode) -> {
                if (isInitialDown) cancelAndClose()
                true
            }
            isSoftLeftKey(keyCode) -> {
                if (isInitialDown && canSendViewOnce) toggleViewOnce()
                true
            }
            keyCode == KeyEvent.KEYCODE_CALL -> true
            else -> super.dispatchKeyEvent(event)
        }
    }

    override fun dismiss() {
        if (recorder.isRecording()) recorder.cancelRecording()
        cancelRecordingActionIfNeeded()
        super.dismiss()
    }

    private fun cancelRecordingActionIfNeeded() {
        if (recordingActionActive) {
            recordingActionActive = false
            onChatAction(TdApi.ChatActionCancel())
        }
    }

    private fun onCenterPressed() {
        if (finished) return
        if (recorder.isRecording()) {
            finishWith(recorder.stopRecording())
        } else {
            startRecording()
        }
    }

    private fun startRecording() {
        val surface = surfaceHolder?.surface
        if (surface == null || !surface.isValid) {
            onStatus("Camera is still starting — try again in a moment", true)
            return
        }
        val started =
            recorder.startRecording(
                preview = surface,
                onTick = { elapsedMs ->
                    timerLabel.text = timerText(elapsedMs)
                    if (recordingActionActive) {
                        onChatAction(TdApi.ChatActionRecordingVideoNote())
                    }
                },
                onAutoStop = { recording -> finishWith(recording) },
            )
        if (!started) {
            onStatus("Could not start the camera — it may be busy, missing, or offer no square video size", true)
            finished = true
            dismiss()
            return
        }
        recordingActionActive = true
        onChatAction(TdApi.ChatActionRecordingVideoNote())
        statusLabel.text = recordingStatusText()
        statusLabel.announceForAccessibility("Video note recording started")
    }

    private fun toggleViewOnce() {
        isViewOnce = !isViewOnce
        statusLabel.text = if (recorder.isRecording()) recordingStatusText() else idleStatusText()
        statusLabel.announceForAccessibility(if (isViewOnce) "View once enabled" else "View once disabled")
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
        if (finished) return
        finished = true
        cancelRecordingActionIfNeeded()
        dismiss()
        if (recording != null && recording.file.exists()) {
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
        if (finished) return
        finished = true
        if (recorder.isRecording()) recorder.cancelRecording()
        cancelRecordingActionIfNeeded()
        dismiss()
        onStatus("Video note discarded", false)
    }

    private fun timerText(elapsedMs: Long): String = "${VideoNoteSpec.elapsedLabel(elapsedMs)} / 1:00 (${VideoNoteSpec.remainingSeconds(elapsedMs)}s left)"
}
