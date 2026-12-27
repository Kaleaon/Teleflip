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
import com.teleflip.app.mcp.SummarizeOutcome
import com.teleflip.app.mcp.TranscribeOutcome
import com.teleflip.app.mcp.TranslationOutcome
import com.teleflip.app.mcp.TtsFileOutcome
import com.teleflip.app.mcp.VisionOutcome
import com.teleflip.app.mcp.tools.describeImageFile
import com.teleflip.app.mcp.tools.isTooLarge
import com.teleflip.app.mcp.tools.speakTextToFile
import com.teleflip.app.mcp.tools.summarizeMessageText
import com.teleflip.app.mcp.tools.transcribeAudioFile
import com.teleflip.app.mcp.tools.translateMessageText
import com.teleflip.app.media.DeviceTts
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.VoiceRecordingCachePruner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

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
    private var startingRecording = false
    private var stoppingRecording = false
    private var recordSessionToken = 0L
    private var ttsPlayer: VoicePlayer? = null
    private var ttsJob: Job? = null
    private var ttsFile: File? = null
    private var ttsPlaying = false
    private var deviceTts: DeviceTts? = null
    private var deviceTtsPlaying = false
    private var visionJob: Job? = null
    private var translateJob: Job? = null
    private var summarizeJob: Job? = null

    private var tvStatus: TextView? = null
    private var tvTranscript: TextView? = null
    private var btnRecord: Button? = null
    private var btnTtsTest: Button? = null
    private var btnTtsDeviceTest: Button? = null
    private var btnTranslateTest: Button? = null
    private var btnSummarizeTest: Button? = null
    private var focusableButtons: List<Button> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_test)
        setupDismissKeys()

        tvStatus = findViewById(R.id.tv_mcp_test_status)
        tvTranscript = findViewById(R.id.tv_mcp_test_transcript)
        btnRecord = findViewById(R.id.btn_mcp_record)
        val btnSendLast = findViewById<Button>(R.id.btn_mcp_send_last)
        btnTtsTest = findViewById(R.id.btn_mcp_tts_test)
        btnTtsDeviceTest = findViewById(R.id.btn_mcp_tts_device_test)
        val btnVisionTest = findViewById<Button>(R.id.btn_mcp_vision_test)
        btnTranslateTest = findViewById(R.id.btn_mcp_translate_test)
        btnSummarizeTest = findViewById(R.id.btn_mcp_summarize_test)
        val btnClose = findViewById<Button>(R.id.btn_mcp_close)

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }
        focusableButtons =
            listOfNotNull(
                btnRecord,
                btnSendLast,
                btnTtsTest,
                btnTtsDeviceTest,
                btnVisionTest,
                btnTranslateTest,
                btnSummarizeTest,
                btnClose,
            )
        focusableButtons.forEach {
            it.onFocusChangeListener = focusChangeListener
        }
        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        if (!McpConfig.isConfigured(config)) {
            tvStatus?.text = context.getString(R.string.mcp_not_configured)
            btnRecord?.setText(R.string.ui_mcptestdialog_open_speech_server_settings)
            btnRecord?.setOnClickListener {
                dismiss()
                onOpenSettings?.invoke()
            }
            btnSendLast?.visibility = View.GONE
            btnTtsTest?.visibility = View.GONE
            btnTtsDeviceTest?.visibility = View.GONE
            btnVisionTest?.visibility = View.GONE
            btnTranslateTest?.visibility = View.GONE
            btnSummarizeTest?.visibility = View.GONE
        } else {
            tvStatus?.setText(R.string.ui_mcptestdialog_ready_record_a_clip_or_send_the_last_one)
            btnRecord?.setOnClickListener {
                if (startingRecording || stoppingRecording) return@setOnClickListener
                if (recording) stopAndSend() else startRecording()
            }
            btnTtsTest?.setOnClickListener { startTtsTest() }
            btnTtsDeviceTest?.setOnClickListener { startDeviceTtsTest() }
            btnVisionTest?.setOnClickListener { startVisionTest() }
            btnTranslateTest?.setOnClickListener { startTranslateTest() }
            btnSummarizeTest?.setOnClickListener { startSummarizeTest() }
            // On-device test button: shown only after a positive readiness
            // probe — same hidden-when-unusable pattern as the server button.
            val engine = DeviceTts(context)
            deviceTts = engine
            engine.ensureReady { available ->
                if (!isShowing) return@ensureReady
                btnTtsDeviceTest?.visibility = if (available) View.VISIBLE else View.GONE
                rebuildFocusChain()
            }
        }

        btnSendLast?.setOnClickListener { sendLastRecording() }
        btnClose?.setOnClickListener { dismiss() }
        rebuildFocusChain(requestInitialFocus = true)
        updateSoftkeys()
    }

    private fun rebuildFocusChain(requestInitialFocus: Boolean = false) {
        val visibleButtons = focusableButtons.filter { it.visibility == View.VISIBLE && it.isEnabled }
        focusableButtons.forEach { button ->
            if (button !in visibleButtons) {
                button.nextFocusUpId = View.NO_ID
                button.nextFocusDownId = View.NO_ID
            }
        }
        if (visibleButtons.isEmpty()) return
        val count = visibleButtons.size
        visibleButtons.forEachIndexed { index, button ->
            button.nextFocusUpId = visibleButtons[(index - 1 + count) % count].id
            button.nextFocusDownId = visibleButtons[(index + 1) % count].id
        }
        val focused = currentFocus
        if (requestInitialFocus || focused == null || focused !in visibleButtons) {
            visibleButtons.first().requestFocus()
        }
    }

    private fun startRecording() {
        if (startingRecording || stoppingRecording || recording) return
        startingRecording = true
        val token = ++recordSessionToken
        val voiceRecorder = VoiceRecorder(context)
        recorder = voiceRecorder
        tvStatus?.setText(R.string.ui_recording_starting)
        voiceRecorder.startRecording(
            onTick = { elapsed ->
                if (token == recordSessionToken && recording) {
                    tvStatus?.let { it.text = it.context.getString(R.string.ui_mcptestdialog_recording, formatElapsed(elapsed)) }
                }
            },
            onStarted = { started ->
                if (token != recordSessionToken || !startingRecording) return@startRecording
                startingRecording = false
                if (!started) {
                    recorder = null
                    tvStatus?.setText(R.string.ui_mcptestdialog_recording_failed)
                    return@startRecording
                }
                recording = true
                btnRecord?.text = context.getString(R.string.mcp_stop_and_send)
                tvStatus?.setText(R.string.ui_mcptestdialog_recording_0_00)
                updateSoftkeys()
            },
        )
    }

    private fun stopAndSend() {
        if (!recording || stoppingRecording) return
        val voiceRecorder = recorder ?: return
        recording = false
        stoppingRecording = true
        val token = recordSessionToken
        btnRecord?.text = context.getString(R.string.mcp_record_clip)
        tvStatus?.setText(R.string.ui_mcptestdialog_stopping)
        voiceRecorder.stopRecording { clip ->
            if (token != recordSessionToken) return@stopRecording
            stoppingRecording = false
            recorder = null
            if (clip == null) {
                tvStatus?.setText(R.string.ui_mcptestdialog_recording_failed)
                return@stopRecording
            }
            tvStatus?.let { it.text = it.context.getString(R.string.ui_mcptestdialog_recorded_s_kb, clip.durationSeconds, clip.file.length() / BYTES_PER_KB) }
            sendFile(clip.file)
        }
    }

    private fun sendLastRecording() {
        val dir = StorageManager.getCacheSubdirectory(context, VoiceRecordingCachePruner.SUBDIR_NAME)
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
                tvStatus?.setText(R.string.ui_mcptestdialog_done)
                val transcript = outcome.result.transcript
                tvTranscript?.let {
                    it.text =
                        it.context.getString(
                            R.string.ui_mcptestdialog_text,
                            context.getString(R.string.mcp_transcript_label),
                            transcript,
                        )
                }
                tvTranscript?.contentDescription = transcript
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

    /**
     * TTS harness (Phase 5a): speak the fixed test sentence — the same
     * ground truth the STT test clip was synthesised from — through the
     * `speak_text` tool, and play the returned WAV. Tapping again while
     * it plays stops it; the button label toggles with the state.
     */
    private fun startTtsTest() {
        if (ttsPlaying) {
            stopTtsTest()
            return
        }
        tvStatus?.text = context.getString(R.string.mcp_tts_reading)
        val client = McpClient(HttpUrlConnectionTransport(), config)
        ttsJob?.cancel()
        ttsJob =
            scope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        val dir = StorageManager.getCacheSubdirectory(context, "tts")
                        val file = File(dir, "tts-test.wav")
                        speakTextToFile(client, TTS_TEST_SENTENCE, file)
                    }
                renderTtsOutcome(outcome)
            }
    }

    private fun renderTtsOutcome(outcome: TtsFileOutcome) {
        when (outcome) {
            is TtsFileOutcome.Success -> {
                val file = outcome.result.file
                ttsFile = file
                val player = VoicePlayer(context)
                ttsPlayer = player
                ttsPlaying = true
                btnTtsTest?.text = context.getString(R.string.mcp_tts_stop)
                val success =
                    player.play(
                        path = file.absolutePath,
                        onError = {
                            stopTtsTest()
                            tvStatus?.setText(R.string.ui_mcptestdialog_unable_to_play_speech)
                        },
                        onCompletion = {
                            stopTtsTest()
                            tvStatus?.setText(R.string.ui_mcptestdialog_done)
                        },
                    )
                if (!success) {
                    stopTtsTest()
                    tvStatus?.setText(R.string.ui_mcptestdialog_unable_to_play_speech)
                } else {
                    tvStatus?.text = context.getString(R.string.mcp_tts_reading)
                }
            }
            is TtsFileOutcome.Failure -> {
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

    private fun stopTtsTest() {
        ttsJob?.cancel()
        ttsJob = null
        ttsPlayer?.stop()
        ttsPlayer = null
        ttsFile?.delete()
        ttsFile = null
        ttsPlaying = false
        btnTtsTest?.text = context.getString(R.string.mcp_tts_test)
    }

    /**
     * On-device TTS harness (Phase 5b): the same test sentence, spoken
     * live through the phone's own engine — no server, no WAV file.
     * Tapping again while it speaks stops it; the label toggles.
     */
    private fun startDeviceTtsTest() {
        if (deviceTtsPlaying) {
            stopDeviceTtsTest()
            return
        }
        val engine = deviceTts ?: return
        tvStatus?.text = context.getString(R.string.mcp_tts_reading_device)
        deviceTtsPlaying = true
        btnTtsDeviceTest?.text = context.getString(R.string.mcp_tts_stop)
        engine.speak(
            TTS_TEST_SENTENCE,
            onDone = {
                stopDeviceTtsTest()
                tvStatus?.setText(R.string.ui_mcptestdialog_done)
            },
            onError = {
                stopDeviceTtsTest()
                tvStatus?.setText(R.string.ui_mcptestdialog_unable_to_play_speech)
            },
        )
    }

    private fun stopDeviceTtsTest() {
        deviceTts?.stop()
        deviceTtsPlaying = false
        btnTtsDeviceTest?.text = context.getString(R.string.mcp_tts_test_device)
    }

    /**
     * Vision harness (Phase 5c): send the bundled test photo to the
     * `describe_image` tool and show the description. A second tap while
     * one is in flight cancels the first. The asset is copied to a temp
     * file first, so the real prepare step runs — it is exercised, not
     * bypassed.
     */
    private fun startVisionTest() {
        tvStatus?.text = context.getString(R.string.mcp_describing)
        val client = McpClient(HttpUrlConnectionTransport(), config)
        visionJob?.cancel()
        visionJob =
            scope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        val assetFile = copyTestAsset()
                        if (assetFile == null) {
                            VisionOutcome.Failure(McpFailure.ToolError(context.getString(R.string.mcp_image_unreadable)))
                        } else {
                            describeImageFile(client, assetFile)
                        }
                    }
                renderVisionOutcome(outcome)
            }
    }

    private fun copyTestAsset(): File? {
        val dir = StorageManager.getCacheSubdirectory(context, "vision")
        val file = File(dir, "mcp_test_image.jpg")
        return try {
            context.assets.open(VISION_TEST_ASSET).use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            file
        } catch (ignored: IOException) {
            null
        }
    }

    private fun renderVisionOutcome(outcome: VisionOutcome) {
        when (outcome) {
            is VisionOutcome.Success -> {
                tvStatus?.setText(R.string.ui_mcptestdialog_done)
                val description = outcome.result.description
                tvTranscript?.let {
                    it.text =
                        it.context.getString(
                            R.string.ui_mcptestdialog_text_2,
                            context.getString(R.string.mcp_description_label),
                            description,
                        )
                }
                tvTranscript?.contentDescription = description
            }
            is VisionOutcome.Failure -> {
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

    /**
     * Translation harness (Phase 5d): send the fixed Spanish test
     * sentence to the `translate_text` tool and show the English
     * translation. A second tap while one is in flight cancels the
     * first. No recording, no asset — translation needs no media.
     */
    private fun startTranslateTest() {
        tvStatus?.text = context.getString(R.string.mcp_translating)
        val client = McpClient(HttpUrlConnectionTransport(), config)
        translateJob?.cancel()
        translateJob =
            scope.launch {
                val outcome = withContext(Dispatchers.IO) { translateMessageText(client, TRANSLATE_TEST_SENTENCE) }
                renderTranslateOutcome(outcome)
            }
    }

    private fun renderTranslateOutcome(outcome: TranslationOutcome) {
        when (outcome) {
            is TranslationOutcome.Success -> {
                tvStatus?.setText(R.string.ui_mcptestdialog_done)
                val result = outcome.result
                val sourceLine =
                    result.sourceLanguage?.let { "\n${context.getString(R.string.mcp_translated_from, translateLanguageName(it))}" }.orEmpty()
                tvTranscript?.let {
                    it.text =
                        it.context.getString(
                            R.string.ui_mcptestdialog_text_3,
                            context.getString(R.string.mcp_translation_label),
                            result.translation,
                            sourceLine,
                        )
                }
                tvTranscript?.contentDescription = result.translation
            }
            is TranslationOutcome.Failure -> {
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

    /**
     * Summarisation harness (Phase 5e): send the fixed TeleFlip passage
     * to the `summarize_text` tool and show the summary. A second tap
     * while one is in flight cancels the first. No recording, no asset —
     * summarisation needs no media.
     */
    private fun startSummarizeTest() {
        tvStatus?.text = context.getString(R.string.mcp_summarizing)
        val client = McpClient(HttpUrlConnectionTransport(), config)
        summarizeJob?.cancel()
        summarizeJob =
            scope.launch {
                val outcome = withContext(Dispatchers.IO) { summarizeMessageText(client, SUMMARIZE_TEST_PASSAGE) }
                renderSummarizeOutcome(outcome)
            }
    }

    private fun renderSummarizeOutcome(outcome: SummarizeOutcome) {
        when (outcome) {
            is SummarizeOutcome.Success -> {
                tvStatus?.setText(R.string.ui_mcptestdialog_done)
                val summary = outcome.result.summary
                tvTranscript?.let {
                    it.text =
                        it.context.getString(
                            R.string.ui_mcptestdialog_text_2,
                            context.getString(R.string.mcp_summary_label),
                            summary,
                        )
                }
                tvTranscript?.contentDescription = summary
            }
            is SummarizeOutcome.Failure -> {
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
        visionJob?.cancel()
        visionJob = null
        translateJob?.cancel()
        translateJob = null
        summarizeJob?.cancel()
        summarizeJob = null
        stopTtsTest()
        stopDeviceTtsTest()
        deviceTts?.shutdown()
        deviceTts = null
        recordSessionToken++
        val shouldCancel = recording || startingRecording || stoppingRecording || recorder != null
        startingRecording = false
        stoppingRecording = false
        recording = false
        if (shouldCancel) {
            recorder?.cancelRecording()
        }
        recorder = null
        super.dismiss()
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

/** Ground truth for the TTS test — the sentence the STT test clip speaks. */
private const val TTS_TEST_SENTENCE = "Hello world, this is a test of the speech server."

/** Bundled test photo for the vision harness (a small house scene). */
private const val VISION_TEST_ASSET = "mcp_test_image.jpg"

/** Fixed Spanish test sentence for the translation harness (ground truth: "Hello, how are you?"). */
private const val TRANSLATE_TEST_SENTENCE = "Hola, ¿cómo estás?"

/**
 * Fixed TeleFlip passage for the summarisation harness (ground-truth
 * keywords: "flip" + "Telegram"). One topic, so any real summary keeps
 * them.
 */
private const val SUMMARIZE_TEST_PASSAGE =
    "TeleFlip is a Telegram client built for flip phones with keypads " +
        "and no touchscreen. It runs on the Schok Classic, a small Android " +
        "Go phone with a physical keypad and a 480 by 800 screen. Because " +
        "the phone has no touchscreen, every screen is navigated with the " +
        "D-pad and soft keys. Messages, voice notes, photos and calls all " +
        "work through the keypad, and a speech server can read messages " +
        "aloud or turn dictation into text."
