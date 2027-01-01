package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.media.PlayerState
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageListAnchorPolicy
import com.teleflip.app.storage.VoiceRecordingCachePruner
import org.drinkless.tdlib.TdApi
import java.util.Locale

/** Host seams back into `MainActivity` for [VoiceRecordingFlow]. */
interface VoiceRecordingHost {
    fun activeChat(): ChatModel?

    fun restoreConversationSoftkeys(chat: ChatModel)

    fun cancelDictation()

    fun stopTts()

    fun cancelPcmIfRecording(): Boolean

    fun onVoiceRecordingAction(
        chat: ChatModel,
        action: TdApi.ChatAction,
    ) {}

    /** Active reply target id, 0 when not replying; media sends carry it. */
    fun activeReplyMessageId(): Long = 0L

    /** Clear reply mode after a media send consumed the reply target. */
    fun clearReplyOrEditMode() {}
}

/**
 * Live views for [VoiceRecordingFlow]; getters because `MainActivity`
 * rebinds them on every screen render.
 */
class VoiceRecordingViews(
    val layoutCompose: () -> LinearLayout?,
    val layoutVoiceRecording: () -> LinearLayout?,
    val tvRecordTimer: () -> TextView?,
    val tvRecordStatus: () -> TextView?,
    val rvMessages: () -> RecyclerView? = { null },
    val tvRecordIcon: () -> TextView? = { null },
)

/**
 * Voice-note recording on the flip phone (push-to-talk / toggle):
 * record, stop-to-review, preview playback, send/discard, and the
 * shared cancel-all-voice-operations path. Extracted verbatim from
 * `MainActivity` (CODE-01 slice 28); the pending recording lives
 * here, reached from `MainActivity` through a delegating property
 * so existing call sites and tests are unchanged. Recorder, player
 * and softkeys arrive as lambdas because they are only ready after
 * `onCreate` wiring.
 */
@Suppress("LongParameterList")
class VoiceRecordingFlow(
    private val activity: AppCompatActivity,
    private val reqAudioPerm: Int,
    private val notify: (String, Boolean) -> Unit,
    private val voiceRecorder: () -> VoiceRecorder,
    private val voicePlayer: () -> VoicePlayer,
    private val softkeyManager: () -> SoftkeyManager,
    private val sendVoiceNote: (
        Long,
        String,
        Int,
        ByteArray,
        Long,
        Boolean,
        Boolean,
        TdApi.MessageSchedulingState?,
    ) -> Unit,
    private val views: VoiceRecordingViews,
    private val host: VoiceRecordingHost,
    private val sendOptionsDialogs: (() -> SendOptionsDialogs)? = null,
) {
    private enum class VoiceFlowState {
        IDLE,
        STARTING,
        RECORDING,
        TRANSITIONING_PAUSE,
        STOPPING,
    }

    private var flowState: VoiceFlowState = VoiceFlowState.IDLE
    private var flowSessionToken: Long = 0L

    var pendingRecording: VoiceRecording? = null
        set(value) {
            val previous = field
            if (previous != null && previous.file.absolutePath != value?.file?.absolutePath) {
                VoiceRecordingCachePruner.unmarkActive(previous.file)
            }
            field = value
            if (value != null) {
                VoiceRecordingCachePruner.markActive(value.file)
            }
        }

    private fun formatVoiceDuration(seconds: Int): String {
        val safeSeconds = seconds.coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", safeSeconds / 60, safeSeconds % 60)
    }

    /*
     * Swap compose box and recording bar without moving the
     * message list (Joe, Dec 18 2026: tapping record shot the
     * view randomly far up the previous messages). The swap
     * resizes the RecyclerView and pulls focus out of it, and
     * the stackFromEnd layout manager re-anchors on relayout.
     * Capture the first visible message + offset first, swap,
     * then pin that anchor back: immediately, so the pending
     * layout lands on it, and once more after layout in case
     * the relayout still drifted.
     */
    private fun swapRecordingBars(showRecording: Boolean) {
        val rv = views.rvMessages()
        val anchor = captureListAnchor(rv)
        if (showRecording) {
            views.layoutVoiceRecording()?.visibility = View.VISIBLE
            views.layoutCompose()?.visibility = View.GONE
            views.layoutVoiceRecording()?.requestFocus()
        } else {
            views.tvRecordIcon()?.text = "🔴"
            views.layoutVoiceRecording()?.visibility = View.GONE
            views.layoutCompose()?.visibility = View.VISIBLE
        }
        restoreListAnchor(rv, anchor)
        rv?.post { restoreListAnchor(rv, anchor, onlyIfDrifted = true) }
    }

    private fun captureListAnchor(rv: RecyclerView?): MessageListAnchorPolicy.Anchor? {
        val lm = rv?.layoutManager as? LinearLayoutManager ?: return null
        val position = lm.findFirstVisibleItemPosition()
        if (position < 0) return null
        val child = lm.findViewByPosition(position) ?: return null
        return MessageListAnchorPolicy.Anchor(
            position = position,
            offsetPx = child.top - (rv?.paddingTop ?: 0),
        )
    }

    private fun restoreListAnchor(
        rv: RecyclerView?,
        anchor: MessageListAnchorPolicy.Anchor?,
        onlyIfDrifted: Boolean = false,
    ) {
        val lm = rv?.layoutManager as? LinearLayoutManager ?: return
        val target =
            MessageListAnchorPolicy.restoreTarget(anchor, lm.itemCount) ?: return
        if (onlyIfDrifted) {
            val current = captureListAnchor(rv)
            if (current != null &&
                !MessageListAnchorPolicy.drifted(
                    target,
                    current.position,
                    current.offsetPx,
                )
            ) {
                return
            }
        }
        lm.scrollToPositionWithOffset(target.position, target.offsetPx)
    }

    fun startVoiceRecordingFlow(chat: ChatModel) {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.RECORD_AUDIO), reqAudioPerm)
            return
        }
        if (flowState != VoiceFlowState.IDLE) return

        if (pendingRecording != null) {
            clearPendingVoiceRecording()
        }

        flowState = VoiceFlowState.STARTING
        val token = ++flowSessionToken

        swapRecordingBars(showRecording = true)
        views.tvRecordIcon()?.text = "🔴"
        views.tvRecordTimer()?.setText(R.string.ui_dictationflow_v_00_00)
        views.tvRecordStatus()?.setText(R.string.ui_recording_starting)
        softkeyManager().update(
            left = "",
            center = "",
            right = "Discard",
            onLeft = null,
            onCenter = null,
            onRight = { cancelVoiceRecordingUI(chat) },
        )

        var errorHandled = false
        voiceRecorder().startRecording(
            onTick = { elapsedSec ->
                if (token == flowSessionToken && flowState == VoiceFlowState.RECORDING) {
                    views.tvRecordTimer()?.text = formatVoiceDuration(elapsedSec)
                    host.onVoiceRecordingAction(chat, TdApi.ChatActionRecordingVoiceNote())
                }
            },
            onError = { error, _ ->
                if (token == flowSessionToken) {
                    errorHandled = true
                    handleVoiceRecordingError(chat, error)
                }
            },
            onStarted = { started ->
                if (token != flowSessionToken || flowState != VoiceFlowState.STARTING) return@startRecording
                if (!started) {
                    flowState = VoiceFlowState.IDLE
                    if (!errorHandled) {
                        handleVoiceRecordingError(chat, VoiceRecorderError.UNKNOWN)
                    }
                    return@startRecording
                }
                flowState = VoiceFlowState.RECORDING
                views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_recording_lsk_pause_ok_stop)
                host.onVoiceRecordingAction(chat, TdApi.ChatActionRecordingVoiceNote())
                AccessibilityAnnouncer.announce(views.layoutVoiceRecording(), "Voice recording started")
                updateActiveRecordingSoftkeys(chat, isPaused = false)
            },
        )
    }

    private fun updateActiveRecordingSoftkeys(
        chat: ChatModel,
        isPaused: Boolean,
    ) {
        softkeyManager().update(
            left = if (isPaused) "Resume" else "Pause",
            center = "Stop",
            right = "Discard",
            onLeft = { toggleVoiceRecordingPause(chat) },
            onCenter = { stopVoiceRecordingForReview(chat) },
            onRight = { cancelVoiceRecordingUI(chat) },
        )
    }

    fun toggleVoiceRecordingPause(chat: ChatModel) {
        if (flowState == VoiceFlowState.STARTING ||
            flowState == VoiceFlowState.TRANSITIONING_PAUSE ||
            flowState == VoiceFlowState.STOPPING
        ) {
            return
        }
        val recorder = voiceRecorder()
        if (!recorder.isRecording()) return
        flowState = VoiceFlowState.TRANSITIONING_PAUSE
        val token = flowSessionToken
        if (recorder.isPaused()) {
            recorder.resumeRecording { resumed ->
                if (token != flowSessionToken) return@resumeRecording
                if (resumed) {
                    flowState = VoiceFlowState.RECORDING
                    views.tvRecordIcon()?.text = "🔴"
                    views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_recording_lsk_pause_ok_stop)
                    AccessibilityAnnouncer.announce(views.layoutVoiceRecording(), "Voice recording resumed")
                    host.onVoiceRecordingAction(chat, TdApi.ChatActionRecordingVoiceNote())
                    updateActiveRecordingSoftkeys(chat, isPaused = false)
                } else {
                    flowState = if (recorder.isRecording()) VoiceFlowState.RECORDING else VoiceFlowState.IDLE
                }
            }
        } else {
            recorder.pauseRecording { paused ->
                if (token != flowSessionToken) return@pauseRecording
                if (paused) {
                    flowState = VoiceFlowState.RECORDING
                    views.tvRecordIcon()?.text = "⏸"
                    views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_paused_lsk_resume_ok_stop)
                    AccessibilityAnnouncer.announce(views.layoutVoiceRecording(), "Voice recording paused")
                    host.onVoiceRecordingAction(chat, TdApi.ChatActionCancel())
                    updateActiveRecordingSoftkeys(chat, isPaused = true)
                } else {
                    flowState = if (recorder.isRecording()) VoiceFlowState.RECORDING else VoiceFlowState.IDLE
                }
            }
        }
    }

    fun stopVoiceRecordingForReview(chat: ChatModel) {
        if (flowState == VoiceFlowState.STARTING || flowState == VoiceFlowState.STOPPING) return
        val recorder = voiceRecorder()
        if (!recorder.isRecording()) return
        flowState = VoiceFlowState.STOPPING
        val token = flowSessionToken
        recorder.stopRecording { recording ->
            if (token != flowSessionToken) return@stopRecording
            flowState = VoiceFlowState.IDLE
            host.onVoiceRecordingAction(chat, TdApi.ChatActionCancel())
            if (recording == null) {
                swapRecordingBars(showRecording = false)
                notify("Recording was too short or empty", true)
                host.restoreConversationSoftkeys(chat)
                return@stopRecording
            }

            pendingRecording = recording
            swapRecordingBars(showRecording = true)
            views.tvRecordIcon()?.text = "🔴"
            views.tvRecordTimer()?.text = formatVoiceDuration(recording.durationSeconds)
            views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_preview_ready_ok_play)
            AccessibilityAnnouncer.announce(views.layoutVoiceRecording(), "Voice recording ready for review")
            updateVoiceReviewSoftkeys(chat, isPlaying = false)
        }
    }

    fun updateVoiceReviewSoftkeys(
        chat: ChatModel,
        isPlaying: Boolean,
    ) {
        softkeyManager().update(
            left = "Discard",
            center = if (isPlaying) "Pause" else "Play",
            right = "Send",
            onLeft = { discardPendingVoiceRecording(chat) },
            onCenter = { togglePendingVoicePlayback(chat) },
            onRight = { showVoiceSendOptions(chat) },
        )
    }

    private fun showVoiceSendOptions(chat: ChatModel) {
        val dialogs = sendOptionsDialogs?.invoke()
        if (dialogs != null) {
            dialogs.showMediaDeliveryMenu(
                chat = chat,
                title = "Send Voice Note",
                normalLabel = "🎤 Send Voice Note",
                allowSpoiler = false,
                allowViewOnce = true,
            ) { selection ->
                sendPendingVoiceRecording(
                    chat = chat,
                    isViewOnce = selection.isViewOnce,
                    disableNotification = selection.disableNotification,
                    schedulingState = selection.schedulingState,
                )
            }
        } else {
            sendPendingVoiceRecording(chat, isViewOnce = false)
        }
    }

    fun togglePendingVoicePlayback(chat: ChatModel) {
        val recording = pendingRecording ?: return
        val path = recording.file.absolutePath
        if (!recording.file.exists() || recording.file.length() <= 0L) {
            discardPendingVoiceRecording(chat, showDiscardToast = false)
            notify("Unable to play voice preview", true)
            return
        }

        when {
            voicePlayer().isPlayingPath(path) -> {
                voicePlayer().pause()
                views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_paused_ok_play)
                updateVoiceReviewSoftkeys(chat, isPlaying = false)
            }
            voicePlayer().isPausedPath(path) -> {
                if (voicePlayer().resume()) {
                    views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_playing_preview)
                    updateVoiceReviewSoftkeys(chat, isPlaying = true)
                } else {
                    notify("Unable to resume voice preview", true)
                }
            }
            voicePlayer().isActivePath(path) -> {
                voicePlayer().stop()
                views.tvRecordTimer()?.text = formatVoiceDuration(recording.durationSeconds)
                views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_preview_ready_ok_play)
                updateVoiceReviewSoftkeys(chat, isPlaying = false)
            }
            else -> startPendingVoicePreview(chat, recording)
        }
    }

    private fun startPendingVoicePreview(
        chat: ChatModel,
        recording: VoiceRecording,
    ) {
        val path = recording.file.absolutePath
        val started =
            voicePlayer().play(
                path = path,
                onProgress = { currentMs, totalMs ->
                    activity.runOnUiThread {
                        if (pendingRecording?.file?.absolutePath == path) {
                            val currentSec = currentMs / 1000
                            val totalSec = if (totalMs > 0) totalMs / 1000 else recording.durationSeconds
                            views.tvRecordTimer()?.let {
                                it.text =
                                    it.context.getString(
                                        R.string.ui_voicerecordingflow_duration_ratio,
                                        formatVoiceDuration(currentSec), formatVoiceDuration(totalSec),
                                    )
                            }
                        }
                    }
                },
                onStateChanged = { state ->
                    activity.runOnUiThread {
                        if (pendingRecording?.file?.absolutePath == path) {
                            handlePendingVoicePlayerState(chat, recording, state)
                        }
                    }
                },
                onError = {
                    activity.runOnUiThread {
                        if (pendingRecording?.file?.absolutePath == path) {
                            discardPendingVoiceRecording(chat, showDiscardToast = false)
                            notify("Unable to play voice preview", true)
                        }
                    }
                },
                onCompletion = {
                    activity.runOnUiThread {
                        if (pendingRecording?.file?.absolutePath == path) {
                            views.tvRecordTimer()?.text = formatVoiceDuration(recording.durationSeconds)
                            views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_preview_ready_ok_play)
                            updateVoiceReviewSoftkeys(chat, isPlaying = false)
                        }
                    }
                },
            )

        if (started) {
            views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_playing_preview)
            updateVoiceReviewSoftkeys(chat, isPlaying = true)
        } else {
            discardPendingVoiceRecording(chat, showDiscardToast = false)
            notify("Unable to play voice preview", true)
        }
    }

    private fun handlePendingVoicePlayerState(
        chat: ChatModel,
        recording: VoiceRecording,
        state: PlayerState,
    ) {
        when (state) {
            PlayerState.PLAYING -> {
                views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_playing_preview)
                updateVoiceReviewSoftkeys(chat, isPlaying = true)
            }
            PlayerState.PAUSED -> {
                views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_paused_ok_play)
                updateVoiceReviewSoftkeys(chat, isPlaying = false)
            }
            PlayerState.COMPLETED, PlayerState.IDLE, PlayerState.ERROR -> {
                views.tvRecordTimer()?.text = formatVoiceDuration(recording.durationSeconds)
                views.tvRecordStatus()?.setText(R.string.ui_voicerecordingflow_preview_ready_ok_play)
                updateVoiceReviewSoftkeys(chat, isPlaying = false)
            }
        }
    }

    fun sendPendingVoiceRecording(
        chat: ChatModel,
        isViewOnce: Boolean = false,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        val recording = pendingRecording ?: return
        pendingRecording = null
        voicePlayer().stop()
        swapRecordingBars(showRecording = false)

        if (recording.file.exists() && recording.file.length() > 0L) {
            val replyId = host.activeReplyMessageId()
            sendVoiceNote(
                chat.id,
                recording.file.absolutePath,
                recording.durationSeconds,
                recording.waveform,
                replyId,
                isViewOnce,
                disableNotification,
                schedulingState,
            )
            if (replyId != 0L) host.clearReplyOrEditMode()
            val statusText =
                when {
                    isViewOnce ->
                        "Sending view-once voice note (${recording.durationSeconds}s)…"
                    schedulingState is TdApi.MessageSchedulingStateSendWhenOnline ->
                        "Scheduling voice note for when online (${recording.durationSeconds}s)…"
                    schedulingState != null ->
                        "Scheduling voice note (${recording.durationSeconds}s)…"
                    disableNotification ->
                        "Sending silent voice note (${recording.durationSeconds}s)…"
                    else ->
                        "Sending voice note (${recording.durationSeconds}s)…"
                }
            notify(statusText, false)
        } else {
            recording.file.delete()
            notify("Recording was too short or empty", true)
        }

        host.restoreConversationSoftkeys(chat)
    }

    fun discardPendingVoiceRecording(
        chat: ChatModel,
        showDiscardToast: Boolean = true,
    ) {
        clearPendingVoiceRecording()
        swapRecordingBars(showRecording = false)
        host.restoreConversationSoftkeys(chat)
        if (showDiscardToast) {
            notify("Recording discarded", false)
        }
    }

    private fun clearPendingVoiceRecording(): Boolean {
        val pending = pendingRecording ?: return false
        pendingRecording = null
        voicePlayer().stop()
        pending.file.delete()
        return true
    }

    fun cancelActiveVoiceOperations(
        targetChat: ChatModel? = host.activeChat(),
        stopMessagePlayback: Boolean = true,
    ) {
        val wasInFlow = flowState != VoiceFlowState.IDLE
        flowSessionToken++
        flowState = VoiceFlowState.IDLE
        host.cancelDictation()
        host.stopTts()
        var needsUiRestore = false
        if (host.cancelPcmIfRecording()) {
            needsUiRestore = true
        }
        val recorder = voiceRecorder()
        if (wasInFlow || recorder.isRecording() || recorder.isStarting()) {
            recorder.cancelRecording()
            (targetChat ?: host.activeChat())?.let {
                host.onVoiceRecordingAction(it, TdApi.ChatActionCancel())
            }
            needsUiRestore = true
        }
        if (clearPendingVoiceRecording()) {
            needsUiRestore = true
        } else if (stopMessagePlayback) {
            voicePlayer().stop()
        }
        if (needsUiRestore) {
            swapRecordingBars(showRecording = false)
            (targetChat ?: host.activeChat())?.let { host.restoreConversationSoftkeys(it) }
        }
    }

    fun cancelVoiceRecordingUI(chat: ChatModel) {
        cancelActiveVoiceOperations(chat)
        notify("Recording discarded", false)
    }

    fun handleVoiceRecordingError(
        chat: ChatModel,
        error: VoiceRecorderError,
    ) {
        val wasRecordingUiVisible = views.layoutVoiceRecording()?.visibility == View.VISIBLE
        cancelActiveVoiceOperations(chat)
        if (wasRecordingUiVisible && views.layoutVoiceRecording()?.visibility == View.VISIBLE) {
            swapRecordingBars(showRecording = false)
            host.restoreConversationSoftkeys(chat)
        }
        notify(voiceRecorderErrorMessage(error), true)
    }

    fun voiceRecorderErrorMessage(error: VoiceRecorderError): String =
        when (error) {
            VoiceRecorderError.PERMISSION_DENIED ->
                "Microphone permission denied. Enable it in Settings."
            VoiceRecorderError.HARDWARE_UNAVAILABLE ->
                "Microphone is unavailable or in use by another app."
            VoiceRecorderError.ENCODER_FAILURE ->
                "Audio encoder failed. Please try again."
            VoiceRecorderError.STORAGE_ERROR ->
                "Unable to save recording. Check available storage."
            VoiceRecorderError.RUNTIME_ERROR ->
                "Recording interrupted by an audio error. Please try again."
            VoiceRecorderError.UNKNOWN ->
                "Failed to record audio. Please try again."
        }
}
