package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.mcp.HttpUrlConnectionTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpTtsHelper
import com.teleflip.app.mcp.TtsFileOutcome
import com.teleflip.app.mcp.TtsSource
import com.teleflip.app.mcp.TtsSourceSelector
import com.teleflip.app.mcp.tools.speakTextToFile
import com.teleflip.app.media.DeviceTts
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Host seams for [ReadAloudDialogs]. */
interface ReadAloudHost {
    fun clearPlayingMessage()

    fun refreshMessageSoftkeys(msg: MessageModel)
}

/**
 * Read-aloud (Phase 5a/5c): one action sends the message text (or
 * its media caption) to the configured MCP server's `speak_text`
 * tool and plays the returned WAV through the shared VoicePlayer,
 * or speaks live through the phone's own TTS engine when that
 * source is chosen/available. Text on screen stays the source of
 * truth; audio is a reading of it. The mic is never involved.
 *
 * CODE-01 slice 18 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], the playing-
 * message marker and message-softkey refresh through [host].
 * Behaviour unchanged; TTS job/file/playing state lives here now.
 */
class ReadAloudDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val voicePlayer: () -> VoicePlayer,
    private val host: ReadAloudHost,
) {
    private var ttsJob: Job? = null
    private var ttsFile: File? = null
    private var ttsPlaying: Pair<Long, Long>? = null
    private var deviceTts: DeviceTts? = null
    private var deviceTtsReady: Boolean? = null

    /** True while [msg] is the message being read aloud. */
    fun isReadingAloud(msg: MessageModel): Boolean = ttsPlaying == msg.chatId to msg.id

    /** Release the device TTS engine (activity teardown). */
    fun shutdownDeviceTts() {
        deviceTts?.shutdown()
    }

    /** Plain-language line for an MCP failure, shared by dictation and read-aloud. */
    fun mcpFailureLine(failure: McpFailure): String =
        when (failure) {
            McpFailure.NotConfigured -> activity.getString(R.string.mcp_not_configured)
            McpFailure.Unreachable -> activity.getString(R.string.mcp_server_unreachable)
            is McpFailure.ServerError -> "Server error (${failure.status})"
            is McpFailure.Protocol -> failure.message
            is McpFailure.ToolError -> failure.text
        }

    fun readMessageAloud(msg: MessageModel) {
        val text = McpTtsHelper.selectSpeakableText(msg.text, msg.mediaCaption)
        if (text == null) {
            notify(activity.getString(R.string.mcp_tts_nothing), true)
            return
        }
        speakTextAloud(
            text,
            msg,
            onError = { line -> notify(line, true) },
        )
    }

    /**
     * Speak [text] through the configured read-aloud source (Phase 5c
     * extraction). [msg] is the message being read, or null for
     * free-standing text (an image description): with a message, playback
     * is tracked in `ttsPlaying` and the message softkeys refresh;
     * without one, only [onDone]/[onError] report back. The length guard
     * and the source selection live here, so every read-aloud — message
     * or description — behaves the same.
     */
    private fun speakTextAloud(
        text: String,
        msg: MessageModel? = null,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        if (McpTtsHelper.isTooLong(text)) {
            onError(activity.getString(R.string.mcp_tts_too_long))
            return
        }
        val source = McpStorage.getTtsSource(activity)
        val configured = McpConfig.isConfigured(McpStorage.getConfig(activity))
        when (TtsSourceSelector.choose(source, configured, deviceTtsReady == true)) {
            TtsSourceSelector.Choice.SERVER -> startServerSpeakAloud(text, msg, onDone, onError)
            TtsSourceSelector.Choice.DEVICE -> speakTextViaDevice(text, msg, onDone, onError)
            TtsSourceSelector.Choice.NONE -> {
                // Readiness unknown or a stale false, and the source could
                // use the device: probe once before giving up.
                if (source != TtsSource.SERVER && deviceTtsReady != true) {
                    getDeviceTts().ensureReady { available ->
                        deviceTtsReady = available
                        when (TtsSourceSelector.choose(source, configured, available)) {
                            TtsSourceSelector.Choice.DEVICE -> speakTextViaDevice(text, msg, onDone, onError)
                            else -> onTtsUnavailable(source, msg, onError)
                        }
                    }
                } else {
                    onTtsUnavailable(source, msg, onError)
                }
            }
        }
    }

    /**
     * No engine is usable for this source. A message read keeps the 5a
     * behaviour (toast + settings dialog); free-standing text only
     * reports the line to its caller.
     */
    private fun onTtsUnavailable(
        source: TtsSource,
        msg: MessageModel?,
        onError: (String) -> Unit,
    ) {
        if (msg != null) {
            showTtsUnavailable(source)
        } else {
            onError(ttsUnavailableLine(source))
        }
    }

    private fun ttsUnavailableLine(source: TtsSource): String =
        if (source == TtsSource.DEVICE) {
            activity.getString(R.string.mcp_tts_device_unavailable)
        } else {
            activity.getString(R.string.mcp_not_configured)
        }

    /** The 5a server path, streaming decoded audio directly into the cache WAV file. */
    private fun startServerSpeakAloud(
        text: String,
        msg: MessageModel? = null,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        val config = McpStorage.getConfig(activity)
        stopTts()
        host.clearPlayingMessage()
        notify(activity.getString(R.string.mcp_tts_reading), false)
        ttsJob =
            activity.lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        val dir = StorageManager.getCacheSubdirectory(activity, "tts")
                        val file = File(dir, "tts-${System.currentTimeMillis()}.wav")
                        val result = speakTextToFile(McpClient(HttpUrlConnectionTransport(), config), text, file)
                        if (result is TtsFileOutcome.Success) {
                            val staleFiles =
                                dir.listFiles { candidate -> candidate.isFile && candidate.name != file.name && candidate.name.startsWith("tts-") }
                            staleFiles?.forEach { stale -> stale.delete() }
                        }
                        result
                    }
                renderSpeakAloudOutcome(msg, text, outcome, onDone, onError)
            }
    }

    private fun renderSpeakAloudOutcome(
        msg: MessageModel?,
        text: String,
        outcome: TtsFileOutcome,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        ttsJob = null
        when (outcome) {
            is TtsFileOutcome.Success -> playSpokenAudio(msg, outcome.result.file, onDone, onError)
            is TtsFileOutcome.Failure -> handleSpeakAloudFailure(msg, text, outcome.failure, onDone, onError)
        }
    }

    /**
     * In AUTO, a transport/protocol server failure falls back to the
     * device engine when one is available; anything else reports the
     * failure line exactly as 5a did.
     */
    private fun handleSpeakAloudFailure(
        msg: MessageModel?,
        text: String,
        failure: McpFailure,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val source = McpStorage.getTtsSource(activity)
        if (source != TtsSource.AUTO || !isTtsFallbackTrigger(failure)) {
            onError(mcpFailureLine(failure))
            return
        }
        getDeviceTts().ensureReady { available ->
            deviceTtsReady = available
            val choice = TtsSourceSelector.choose(TtsSource.AUTO, true, available, serverFailed = true)
            if (choice == TtsSourceSelector.Choice.DEVICE) {
                speakTextViaDevice(text, msg, onDone, onError)
            } else {
                onError(mcpFailureLine(failure))
            }
        }
    }

    /** Transport/protocol failures may fall back; input errors may not. */
    private fun isTtsFallbackTrigger(failure: McpFailure): Boolean =
        when (failure) {
            McpFailure.NotConfigured -> true
            McpFailure.Unreachable -> true
            is McpFailure.ServerError -> true
            is McpFailure.Protocol -> true
            is McpFailure.ToolError -> false
        }

    /** Speak [text] live through the phone's own TTS engine. */
    private fun speakTextViaDevice(
        text: String,
        msg: MessageModel? = null,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        getDeviceTts().ensureReady { available ->
            deviceTtsReady = available
            if (!available) {
                onError(activity.getString(R.string.mcp_tts_device_unavailable))
                return@ensureReady
            }
            stopTts()
            if (msg != null) {
                ttsPlaying = msg.chatId to msg.id
            }
            notify(activity.getString(R.string.mcp_tts_reading_device), false)
            getDeviceTts().speak(
                text,
                onDone = {
                    stopTts(msg)
                    onDone()
                },
                onError = {
                    stopTts(msg)
                    onError("Unable to play speech")
                },
            )
            if (msg != null) {
                host.refreshMessageSoftkeys(msg)
            }
        }
    }

    private fun getDeviceTts(): DeviceTts {
        var engine = deviceTts
        if (engine == null) {
            engine = DeviceTts(activity)
            deviceTts = engine
        }
        return engine
    }

    /**
     * No engine is usable for this source. DEVICE-only toasts the
     * device line; anything else keeps the 5a behaviour (toast +
     * settings dialog), which is only reachable when no device engine
     * is available either.
     */
    private fun showTtsUnavailable(source: TtsSource) {
        if (source == TtsSource.DEVICE) {
            notify(activity.getString(R.string.mcp_tts_device_unavailable), true)
        } else {
            notify(activity.getString(R.string.mcp_not_configured), true)
            McpSettingsDialog(activity, telegramManager.keypadTimeoutMs).show()
        }
    }

    /** Play the streamed WAV cache file through the shared player. */
    private fun playSpokenAudio(
        msg: MessageModel?,
        file: File,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        ttsFile = file
        if (msg != null) {
            ttsPlaying = msg.chatId to msg.id
        }
        val success =
            voicePlayer().play(
                path = file.absolutePath,
                onError = {
                    stopTts(msg)
                    onError("Unable to play speech")
                },
                onCompletion = {
                    stopTts(msg)
                    onDone()
                },
            )
        if (!success) {
            stopTts(msg)
            onError("Unable to play speech")
        } else if (msg != null) {
            host.refreshMessageSoftkeys(msg)
        }
    }

    /**
     * Stop a read-aloud in progress: cancel the synthesis job, stop the
     * player only when it is playing the TTS file (never a voice note the
     * user started after the read), delete the temp file. [msg] refreshes
     * that message's softkeys when the caller has it in scope.
     */
    fun stopTts(msg: MessageModel? = null) {
        ttsJob?.cancel()
        ttsJob = null
        val file = ttsFile
        if (file != null && voicePlayer().isActivePath(file.absolutePath)) {
            voicePlayer().stop()
        }
        deviceTts?.stop()
        file?.delete()
        ttsFile = null
        ttsPlaying = null
        if (msg != null) {
            host.refreshMessageSoftkeys(msg)
        }
    }

    /** Read free-standing text aloud (image descriptions and translations) — no message attached. */
    fun readTextAloud(
        text: String,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        speakTextAloud(
            text,
            onDone = onDone,
            onError = { line ->
                notify(line, true)
                onError(line)
            },
        )
    }
}
