package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.mcp.HttpUrlConnectionTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.TranscribeOutcome
import com.teleflip.app.mcp.tools.isTooLarge
import com.teleflip.app.mcp.tools.transcribeAudioFile
import com.teleflip.app.media.VoiceRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * MCP speech test harness (Phase 3a).
 *
 * Record-then-send, never stream: a clip is recorded with the existing
 * [VoiceRecorder], stopped, then uploaded to the `transcribe_audio`
 * tool. All controls are full-width buttons — no key interception, no
 * new key meanings. Until a server is set up (Phase 0, Q1) the dialog
 * opens in a "not set up yet" state that leads to [McpSettingsDialog].
 *
 * The network runs in the passed [scope] (the activity's
 * `lifecycleScope`); the job and any live recording are released in
 * [dismiss], so a dismissed dialog never holds the mic.
 */
@Suppress("MagicNumber")
class McpTestDialog(
    context: Context,
    private val scope: CoroutineScope,
    private val config: McpConfig,
    private val onOpenSettings: (() -> Unit)? = null,
) : BaseDialog(context) {
    private var recorder: VoiceRecorder? = null
    private var sendJob: Job? = null
    private var recording = false

    private var tvStatus: TextView? = null
    private var tvTranscript: TextView? = null
    private var btnRecord: Button? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_test)
        setupDismissKeys()

        tvStatus = findViewById(R.id.tv_mcp_test_status)
        tvTranscript = findViewById(R.id.tv_mcp_test_transcript)
        btnRecord = findViewById(R.id.btn_mcp_record)
        val btnSendLast = findViewById<Button>(R.id.btn_mcp_send_last)
        val btnClose = findViewById<Button>(R.id.btn_mcp_close)

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }
        listOfNotNull(btnRecord, btnSendLast, btnClose).forEach {
            it.onFocusChangeListener = focusChangeListener
        }
        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        btnRecord?.nextFocusUpId = R.id.btn_mcp_close
        btnRecord?.nextFocusDownId = R.id.btn_mcp_send_last
        btnSendLast?.nextFocusUpId = R.id.btn_mcp_record
        btnSendLast?.nextFocusDownId = R.id.btn_mcp_close
        btnClose?.nextFocusUpId = R.id.btn_mcp_send_last

        if (!McpConfig.isConfigured(config)) {
            tvStatus?.text = context.getString(R.string.mcp_not_configured)
            btnRecord?.text = "Open MCP settings"
            btnRecord?.setOnClickListener {
                dismiss()
                onOpenSettings?.invoke()
            }
        } else {
            tvStatus?.text = "Ready — record a clip, or send the last one"
            btnRecord?.setOnClickListener {
                if (recording) stopAndSend() else startRecording()
            }
        }

        btnSendLast?.setOnClickListener { sendLastRecording() }
        btnClose?.setOnClickListener { dismiss() }
        updateSoftkeys()
    }

    private fun startRecording() {
        val voiceRecorder = VoiceRecorder(context)
        recorder = voiceRecorder
        val started =
            voiceRecorder.startRecording { elapsed ->
                tvStatus?.text = "Recording… (${formatElapsed(elapsed)})"
            }
        if (!started) {
            recorder = null
            tvStatus?.text = "Recording failed"
            return
        }
        recording = true
        btnRecord?.text = context.getString(R.string.mcp_stop_and_send)
        tvStatus?.text = "Recording… (0:00)"
        updateSoftkeys()
    }

    private fun stopAndSend() {
        val voiceRecorder = recorder ?: return
        recording = false
        btnRecord?.text = context.getString(R.string.mcp_record_clip)
        val clip = voiceRecorder.stopRecording()
        recorder = null
        if (clip == null) {
            tvStatus?.text = "Recording failed"
            return
        }
        tvStatus?.text = "Recorded (${clip.durationSeconds} s, ${clip.file.length() / BYTES_PER_KB} KB)"
        sendFile(clip.file)
    }

    private fun sendLastRecording() {
        val dir = File(context.cacheDir, "voice_recordings")
        val latest =
            dir
                .listFiles { file -> file.isFile && file.name.endsWith(".m4a") }
                ?.sortedByDescending { it.name }
                ?.firstOrNull()
        if (latest == null) {
            tvStatus?.text = context.getString(R.string.mcp_no_recording)
            return
        }
        sendFile(latest)
    }

    private fun sendFile(file: File) {
        // The file may have been evicted between listing and sending.
        if (!file.exists()) {
            tvStatus?.text = context.getString(R.string.mcp_no_recording)
            return
        }
        if (isTooLarge(file)) {
            tvStatus?.text = context.getString(R.string.mcp_recording_too_long)
            return
        }
        tvStatus?.text = context.getString(R.string.mcp_sending)
        tvTranscript?.text = ""
        val client = McpClient(HttpUrlConnectionTransport(), config)
        sendJob?.cancel()
        sendJob =
            scope.launch {
                val outcome = withContext(Dispatchers.IO) { transcribeAudioFile(client, file, "en") }
                renderOutcome(outcome)
            }
    }

    private fun renderOutcome(outcome: TranscribeOutcome) {
        when (outcome) {
            is TranscribeOutcome.Success -> {
                tvStatus?.text = "Done"
                val transcript = outcome.result.transcript
                tvTranscript?.text = "${context.getString(R.string.mcp_transcript_label)} \"$transcript\""
                tvTranscript?.announceForAccessibility(transcript)
            }
            is TranscribeOutcome.Failure -> {
                tvStatus?.text =
                    when (val failure = outcome.failure) {
                        McpFailure.NotConfigured -> context.getString(R.string.mcp_not_configured)
                        McpFailure.Unreachable -> context.getString(R.string.mcp_server_unreachable)
                        is McpFailure.ServerError -> "Server error (${failure.status})"
                        is McpFailure.Protocol -> failure.message
                        is McpFailure.ToolError -> failure.text
                    }
            }
        }
    }

    private fun formatElapsed(seconds: Int): String = "${seconds / SECONDS_PER_MINUTE}:${"%02d".format(seconds % SECONDS_PER_MINUTE)}"

    private fun updateSoftkeys() {
        setupSoftkeys(
            left = "",
            center = "Select",
            right = "Close",
            onLeft = null,
            onCenter = {
                val current = currentFocus
                if (current is Button) current.performClick()
            },
            onRight = { dismiss() },
        )
    }

    override fun dismiss() {
        sendJob?.cancel()
        if (recording) {
            recorder?.cancelRecording()
            recording = false
        }
        recorder = null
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

private const val SECONDS_PER_MINUTE = 60
private const val BYTES_PER_KB = 1024L
