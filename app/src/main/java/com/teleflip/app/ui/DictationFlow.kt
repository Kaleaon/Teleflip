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
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.mcp.HttpUrlConnectionTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpVoiceInputHelper
import com.teleflip.app.mcp.SttResult
import com.teleflip.app.mcp.TranscribeOutcome
import com.teleflip.app.media.DeviceStt
import com.teleflip.app.media.GoogleStt
import com.teleflip.app.media.PcmRecorder
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DictationEnginePolicy
import com.teleflip.app.storage.McpStorage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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
    private var dictationSessionToken: Long = 0L
    private var isStartingDictation = false
    private var isStoppingDictation = false
    private var pcmRecorder: PcmRecorder? = null
    private val sttLock = Any()
    private var deviceStt: DeviceStt? = null
    private var idleReleaseJob: Job? = null
    private var googleStt: GoogleStt? = null
    private var dictationChat: ChatModel? = null

    internal var idleReleaseDelayMs: Long = DEFAULT_IDLE_RELEASE_MS
    internal var releaseDispatcher: CoroutineDispatcher = Dispatchers.IO
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    internal var deviceSttFactory: (File) -> DeviceStt = ::DeviceStt
    internal var pcmRecorderFactory: () -> PcmRecorder = { PcmRecorder(activity) }

    /** True while a dictation recording is live or transitioning (key routing check). */
    fun isDictating(): Boolean = dictationEngine != null || isStartingDictation || isStoppingDictation

    /** Drop any in-flight dictation job and engine/config state. */
    fun cancelDictation() {
        dictationSessionToken++
        isStartingDictation = false
        isStoppingDictation = false
        dictationJob?.cancel()
        dictationJob = null
        dictationConfig = null
        dictationEngine = null
        dictationChat = null
        googleStt?.cancel()
    }

    /** Cancel the on-device PCM recorder; true if it was recording or starting. */
    fun cancelPcmIfRecording(): Boolean {
        val recorder = pcmRecorder ?: return false
        if (!recorder.isRecording() && !recorder.isStarting()) return false
        recorder.cancelRecording()
        return true
    }

    /**
     * Release the on-device speech engine without blocking the main
     * thread (idle timeout, activity stop/destroy, or memory trim).
     */
    fun shutdownDeviceStt() {
        googleStt?.shutdown()
        googleStt = null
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
        if (isStartingDictation || isStoppingDictation || dictationEngine != null) return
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
        // Dec 14, 2026: the phone's built-in recognizer (Google speech
        // service where the handset ships one) sits between the MCP
        // server and the Vosk model — no download, no server needed.
        // Bare Go builds without a recognition service report false
        // here and fall through exactly as before.
        val googleAvailable = GoogleStt.isAvailable(activity)
        val unavailable =
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = McpConfig.isConfigured(config),
                onDeviceModelReady = modelReady,
                googleRecognizerAvailable = googleAvailable,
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
                googleRecognizerAvailable = googleAvailable,
            )
        if (engine == DictationEnginePolicy.Engine.GOOGLE_BUILTIN) {
            startGoogleDictation(chat)
            return
        }

        isStartingDictation = true
        val token = ++dictationSessionToken

        views.layoutVoiceRecording()?.visibility = View.VISIBLE
        views.layoutVoiceRecording()?.requestFocus()
        views.layoutCompose()?.visibility = View.GONE
        views.tvRecordTimer()?.setText(R.string.ui_dictationflow_v_00_00)
        views.tvRecordStatus()?.setText(R.string.ui_recording_starting)
        softkeyManager().update(
            left = "Cancel",
            center = "",
            right = "Discard",
            onLeft = { cancelDictationUI(chat) },
            onCenter = null,
            onRight = { cancelDictationUI(chat) },
        )

        val onTick: (Int) -> Unit = { elapsedSec ->
            if (token == dictationSessionToken && dictationEngine == engine) {
                val min = elapsedSec / 60
                val sec = elapsedSec % 60
                views.tvRecordTimer()?.text = String.format("%02d:%02d", min, sec)
            }
        }
        var errorHandled = false
        if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
            val recorder = pcmRecorder ?: pcmRecorderFactory().also { pcmRecorder = it }
            recorder.startRecording(
                onTick = onTick,
                onStarted = { started ->
                    handleDictationStartResult(token, chat, engine, config, started, errorHandled = false)
                },
            )
        } else {
            voiceRecorder().startRecording(
                onTick = onTick,
                onError = { error, _ ->
                    if (token == dictationSessionToken) {
                        errorHandled = true
                        isStartingDictation = false
                        host.handleVoiceRecordingError(chat, error)
                    }
                },
                onStarted = { started ->
                    handleDictationStartResult(token, chat, engine, config, started, errorHandled)
                },
            )
        }
    }

    private fun handleDictationStartResult(
        token: Long,
        chat: ChatModel,
        engine: DictationEnginePolicy.Engine,
        config: McpConfig,
        started: Boolean,
        errorHandled: Boolean,
    ) {
        if (token != dictationSessionToken || !isStartingDictation) return
        isStartingDictation = false
        if (!started) {
            if (!errorHandled) {
                host.handleVoiceRecordingError(chat, VoiceRecorderError.UNKNOWN)
            }
            return
        }
        dictationEngine = engine
        dictationConfig = if (engine == DictationEnginePolicy.Engine.MCP_SERVER) config else null
        views.tvRecordStatus()?.setText(R.string.ui_dictationflow_recording_press_ok_to_transcribe)
        AccessibilityAnnouncer.announce(views.layoutVoiceRecording(), "Recording for dictation started")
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
        if (isStartingDictation || isStoppingDictation) return
        cancelIdleReleaseTimer()
        val engine = dictationEngine ?: return
        if (engine == DictationEnginePolicy.Engine.GOOGLE_BUILTIN) {
            // The recognizer delivers its result asynchronously; the
            // recording screen stays up until finishGoogleDictation.
            views.tvRecordStatus()?.setText(R.string.ui_dictationflow_transcribing)
            googleStt?.stop()
            return
        }
        val config = dictationConfig
        dictationEngine = null
        dictationConfig = null
        isStoppingDictation = true
        val token = dictationSessionToken
        views.layoutVoiceRecording()?.visibility = View.GONE
        views.layoutCompose()?.visibility = View.VISIBLE
        host.restoreConversationSoftkeys(chat)

        val onStopped: (VoiceRecording?) -> Unit = { recording ->
            if (token != dictationSessionToken) {
                if (recording != null) {
                    CoroutineScope(ioDispatcher).launch {
                        runCatching { recording.file.delete() }
                    }
                }
            } else {
                isStoppingDictation = false
                if (recording == null) {
                    notify("Recording was too short or empty", true)
                } else {
                    launchTranscription(engine, config, recording)
                }
            }
        }

        if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
            val recorder = pcmRecorder
            if (recorder != null) {
                recorder.stopRecording(onStopped)
            } else {
                onStopped(null)
            }
        } else {
            voiceRecorder().stopRecording(onStopped)
        }
    }

    private fun launchTranscription(
        engine: DictationEnginePolicy.Engine,
        config: McpConfig?,
        recording: VoiceRecording,
    ) {
        notify("Transcribing…", false)
        dictationJob?.cancel()
        dictationJob =
            activity.lifecycleScope.launch {
                try {
                    val outcome =
                        withContext(ioDispatcher) {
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
                    withContext(NonCancellable + ioDispatcher) {
                        runCatching { recording.file.delete() }
                    }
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
                AccessibilityAnnouncer.announce(composeInput, transcript)
                notify("Dictation inserted", false)
            }
            is TranscribeOutcome.Failure -> {
                notify(host.mcpFailureLine(outcome.failure), true)
            }
        }
    }

    /**
     * Built-in recognizer dictation: same recording screen and
     * softkeys as the clip engines, but the platform service listens
     * live — partial results show on the status line, Center stops
     * and inserts, Cancel/Discard abandon. Never auto-sends.
     */
    private fun startGoogleDictation(chat: ChatModel) {
        views.layoutCompose()?.visibility = View.GONE
        views.layoutVoiceRecording()?.visibility = View.VISIBLE
        views.tvRecordTimer()?.setText(R.string.ui_dictationflow_v_00_00)
        views.tvRecordStatus()?.setText(R.string.ui_dictationflow_listening_press_ok_when_done)
        val recognizer = googleStt ?: GoogleStt(activity).also { googleStt = it }
        val started =
            recognizer.start(
                onPartial = { partial ->
                    views.tvRecordStatus()?.let { it.text = it.context.getString(R.string.ui_dictationflow_listening, partial) }
                },
                onResult = { transcript ->
                    finishGoogleDictation(transcript, null)
                },
                onError = { message ->
                    finishGoogleDictation(null, message)
                },
            )
        if (!started) {
            views.layoutVoiceRecording()?.visibility = View.GONE
            views.layoutCompose()?.visibility = View.VISIBLE
            host.restoreConversationSoftkeys(chat)
            notify(
                "Built-in dictation could not start on this phone — " +
                    "a speech server or the on-device voice model still works",
                true,
            )
            return
        }
        dictationEngine = DictationEnginePolicy.Engine.GOOGLE_BUILTIN
        dictationConfig = null
        dictationChat = chat
        AccessibilityAnnouncer.announce(views.layoutVoiceRecording(), "Listening for dictation started")
        softkeyManager().update(
            left = "Cancel",
            center = "Stop & Transcribe",
            right = "Discard",
            onLeft = { cancelDictationUI(chat) },
            onCenter = { stopAndTranscribe(chat) },
            onRight = { cancelDictationUI(chat) },
        )
    }

    private fun finishGoogleDictation(
        transcript: String?,
        error: String?,
    ) {
        val chat = dictationChat
        dictationEngine = null
        dictationConfig = null
        dictationChat = null
        views.layoutVoiceRecording()?.visibility = View.GONE
        views.layoutCompose()?.visibility = View.VISIBLE
        if (chat != null) host.restoreConversationSoftkeys(chat)
        if (error != null) {
            notify(error, true)
            return
        }
        insertDictationOutcome(
            TranscribeOutcome.Success(
                SttResult(
                    transcript = transcript.orEmpty(),
                    language = null,
                    isError = false,
                    errorText = null,
                ),
            ),
        )
    }

    private fun cancelDictationUI(chat: ChatModel) {
        host.cancelActiveVoiceOperations(chat)
        notify("Recording discarded", false)
    }

    companion object {
        internal const val DEFAULT_IDLE_RELEASE_MS: Long = 60_000L
    }
}
