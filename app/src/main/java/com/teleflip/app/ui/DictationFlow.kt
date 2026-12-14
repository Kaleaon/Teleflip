package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.mcp.HttpUrlConnectionTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpVoiceInputHelper
import com.teleflip.app.mcp.TranscribeOutcome
import com.teleflip.app.media.DeviceStt
import com.teleflip.app.media.PcmRecorder
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DictationEnginePolicy
import com.teleflip.app.storage.McpStorage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Host seams back into `MainActivity` for [DictationFlow]. */
interface DictationHost {
    fun handleVoiceRecordingError(
        chat: ChatModel,
        error: VoiceRecorderError,
    )

    fun cancelActiveVoiceOperations(chat: ChatModel)

    fun restoreConversationSoftkeys(chat: ChatModel)

    fun mcpFailureLine(failure: McpFailure): String
}

/**
 * Live conversation-screen views for [DictationFlow]; getters because
 * `MainActivity` rebinds them on every conversation render.
 */
class DictationViews(
    val layoutCompose: () -> View?,
    val layoutVoiceRecording: () -> View?,
    val tvRecordTimer: () -> TextView?,
    val tvRecordStatus: () -> TextView?,
    val etComposeInput: () -> EditText?,
    val composeInputEngine: () -> KeypadInputEngine?,
)

/**
 * Dictation (Phase 4a — MCP speech-to-text into the compose box):
 * same recording screen as a voice note, new stop action — the clip
 * is transcribed on the configured MCP server (or on-device) and the
 * transcript is inserted at the compose-box cursor. Never auto-sends;
 * the user reviews + Sends. The Call and Center keys route here
 * while dictating via `MainActivity.stopRecordingFlow` because their
 * key dispatch intercepts recording before the softkeys run.
 *
 * CODE-01 slice 21 (standards gap list §5): extracted verbatim from
 * `MainActivity`; toasts go through [notify], the recording/compose
 * views through [views], voice-operation teardown through [host].
 * Behaviour unchanged; the dictation state lives here now.
 */
class DictationFlow(
    private val activity: AppCompatActivity,
    private val notify: (String, Boolean) -> Unit,
    private val keypadTimeoutMs: () -> Long,
    private val reqAudioPerm: Int,
    private val voiceRecorder: () -> VoiceRecorder,
    private val softkeyManager: () -> SoftkeyManager,
    private val views: DictationViews,
    private val host: DictationHost,
) {
    private var dictationJob: Job? = null
    private var dictationConfig: McpConfig? = null
    private var dictationEngine: DictationEnginePolicy.Engine? = null
    private var pcmRecorder: PcmRecorder? = null
    private val sttLock = Any()
    private var deviceStt: DeviceStt? = null
    private var idleReleaseJob: Job? = null

    internal var idleReleaseDelayMs: Long = DEFAULT_IDLE_RELEASE_MS
    internal var releaseDispatcher: CoroutineDispatcher = Dispatchers.IO
    internal var deviceSttFactory: (File) -> DeviceStt = ::DeviceStt

    /** True while a dictation recording is live (key routing check). */
    fun isDictating(): Boolean = dictationEngine != null

    /** Drop any in-flight dictation job and engine/config state. */
    fun cancelDictation() {
        dictationJob?.cancel()
        dictationJob = null
        dictationConfig = null
        dictationEngine = null
    }

    /** Cancel the on-device PCM recorder; true if it was recording. */
    fun cancelPcmIfRecording(): Boolean {
        if (pcmRecorder?.isRecording() != true) return false
        pcmRecorder?.cancelRecording()
        return true
    }

    /**
     * Release the on-device speech engine without blocking the main
     * thread (idle timeout, activity stop/destroy, or memory trim).
     */
    fun shutdownDeviceStt() {
        val stt =
            synchronized(sttLock) {
                idleReleaseJob?.cancel()
                idleReleaseJob = null
                val current = deviceStt
                deviceStt = null
                current
            }
        if (stt != null) {
            CoroutineScope(releaseDispatcher).launch {
                stt.shutdown()
            }
        }
    }

    internal fun getOrCreateDeviceStt(modelDir: File): DeviceStt =
        synchronized(sttLock) {
            deviceStt ?: deviceSttFactory(modelDir).also { deviceStt = it }
        }

    private fun hasDeviceStt(): Boolean = synchronized(sttLock) { deviceStt != null }

    private fun cancelIdleReleaseTimer() {
        synchronized(sttLock) {
            idleReleaseJob?.cancel()
            idleReleaseJob = null
        }
    }

    internal fun scheduleIdleRelease() {
        synchronized(sttLock) {
            idleReleaseJob?.cancel()
            idleReleaseJob =
                activity.lifecycleScope.launch {
                    delay(idleReleaseDelayMs)
                    shutdownDeviceStt()
                }
        }
    }

    fun startDictationFlow(chat: ChatModel) {
        cancelIdleReleaseTimer()
        if (dictationJob?.isActive == true) {
            notify("Already transcribing…", false)
            return
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.RECORD_AUDIO), reqAudioPerm)
            return
        }
        val config = McpStorage.getConfig(activity)
        // B10: engine choice lives in DictationEnginePolicy — MCP server
        // when configured, on-device Vosk when its model is downloaded,
        // otherwise explain and open settings as before. The engine is
        // decided at record start because the clip format differs:
        // server clips are AAC, on-device clips are raw PCM.
        val modelDir =
            java.io.File(
                activity.filesDir,
                "${DictationEnginePolicy.MODEL_DIR}/${DictationEnginePolicy.MODEL_NAME}",
            )
        val modelReady =
            DictationEnginePolicy.modelReady(
                DictationEnginePolicy.MODEL_MARKERS
                    .filter { java.io.File(modelDir, it).isFile }
                    .toSet(),
            )
        val unavailable =
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = McpConfig.isConfigured(config),
                onDeviceModelReady = modelReady,
            )
        if (unavailable != null) {
            notify(unavailable, true)
            McpSettingsDialog(activity, keypadTimeoutMs()).show()
            return
        }
        val engine =
            DictationEnginePolicy.decide(
                mcpConfigured = McpConfig.isConfigured(config),
                onDeviceModelReady = modelReady,
            )

        views.layoutVoiceRecording()?.visibility = View.VISIBLE
        views.layoutVoiceRecording()?.requestFocus()
        views.layoutCompose()?.visibility = View.GONE
        views.tvRecordTimer()?.text = "00:00"
        views.tvRecordStatus()?.text = "Recording… (Press OK to Transcribe)"

        val onTick: (Int) -> Unit = { elapsedSec ->
            val min = elapsedSec / 60
            val sec = elapsedSec % 60
            views.tvRecordTimer()?.text = String.format("%02d:%02d", min, sec)
        }
        var errorHandled = false
        val started =
            if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
                val recorder = pcmRecorder ?: PcmRecorder(activity).also { pcmRecorder = it }
                recorder.startRecording(onTick)
            } else {
                voiceRecorder().startRecording(
                    onTick = onTick,
                    onError = { error, _ ->
                        errorHandled = true
                        host.handleVoiceRecordingError(chat, error)
                    },
                )
            }

        if (!started) {
            if (!errorHandled) {
                host.handleVoiceRecordingError(chat, VoiceRecorderError.UNKNOWN)
            }
            return
        }
        dictationEngine = engine
        dictationConfig = if (engine == DictationEnginePolicy.Engine.MCP_SERVER) config else null

        views.layoutVoiceRecording()?.announceForAccessibility("Recording for dictation started")

        updateDictationSoftkeys(chat)
    }

    fun updateDictationSoftkeys(chat: ChatModel) {
        softkeyManager().update(
            left = "Cancel",
            center = "Stop & Transcribe",
            right = "Discard",
            onLeft = { cancelDictationUI(chat) },
            onCenter = { stopAndTranscribe(chat) },
            onRight = { cancelDictationUI(chat) },
        )
    }

    fun stopAndTranscribe(chat: ChatModel) {
        cancelIdleReleaseTimer()
        val engine = dictationEngine ?: return
        val config = dictationConfig
        dictationEngine = null
        dictationConfig = null
        val recording =
            if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
                pcmRecorder?.stopRecording()
            } else {
                voiceRecorder().stopRecording()
            }
        views.layoutVoiceRecording()?.visibility = View.GONE
        views.layoutCompose()?.visibility = View.VISIBLE
        host.restoreConversationSoftkeys(chat)
        if (recording == null || !recording.file.exists()) {
            notify("Recording was too short or empty", true)
            return
        }
        notify("Transcribing…", false)
        dictationJob?.cancel()
        dictationJob =
            activity.lifecycleScope.launch {
                try {
                    val outcome =
                        withContext(Dispatchers.IO) {
                            if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
                                val modelDir =
                                    File(
                                        activity.filesDir,
                                        "${DictationEnginePolicy.MODEL_DIR}/${DictationEnginePolicy.MODEL_NAME}",
                                    )
                                val stt = getOrCreateDeviceStt(modelDir)
                                McpVoiceInputHelper.transcribeClipOffline(stt, recording.file)
                            } else {
                                McpVoiceInputHelper.transcribeClip(
                                    McpClient(HttpUrlConnectionTransport(), config!!),
                                    recording.file,
                                )
                            }
                        }
                    insertDictationOutcome(outcome)
                } finally {
                    if (engine == DictationEnginePolicy.Engine.ON_DEVICE && hasDeviceStt()) {
                        scheduleIdleRelease()
                    }
                }
            }
    }

    private fun insertDictationOutcome(outcome: TranscribeOutcome) {
        when (outcome) {
            is TranscribeOutcome.Success -> {
                val transcript = outcome.result.transcript
                if (transcript.isBlank()) {
                    notify("Nothing heard — try again", true)
                    return
                }
                val engine = views.composeInputEngine()
                if (engine == null) {
                    notify("Could not insert dictation", true)
                    return
                }
                val composeInput = views.etComposeInput()
                val existing = composeInput?.text?.toString().orEmpty()
                val start = composeInput?.selectionStart ?: existing.length
                val end = composeInput?.selectionEnd ?: existing.length
                val plan = McpVoiceInputHelper.planInsert(existing, start, end, transcript)
                engine.insertText(plan.text)
                composeInput?.setSelection(plan.cursorOffset.coerceIn(0, composeInput?.text?.length ?: plan.cursorOffset))
                composeInput?.announceForAccessibility(transcript)
                notify("Dictation inserted", false)
            }
            is TranscribeOutcome.Failure -> {
                notify(host.mcpFailureLine(outcome.failure), true)
            }
        }
    }

    private fun cancelDictationUI(chat: ChatModel) {
        host.cancelActiveVoiceOperations(chat)
        notify("Recording discarded", false)
    }

    companion object {
        internal const val DEFAULT_IDLE_RELEASE_MS: Long = 60_000L
    }
}
