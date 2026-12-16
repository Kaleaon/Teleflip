package com.teleflip.app.ui

import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.Screen
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.formatElapsedTotal
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import java.io.File

/** Host seams back into `MainActivity` for [VoicePlaybackFlow]. */
interface VoicePlaybackHost {
    fun currentScreen(): Screen

    fun activeChat(): ChatModel?

    fun withDownloadedMedia(
        msg: MessageModel,
        onReady: (MessageModel) -> Unit,
    )

    fun updateSoftkeysForFocusedMessage(
        chat: ChatModel,
        msg: MessageModel,
    )

    fun showToast(
        msg: String,
        isError: Boolean,
    )

    fun openMessageContent(
        chatId: Long,
        messageId: Long,
    ) {}
}

/**
 * Live views for [VoicePlaybackFlow]; getters because `MainActivity`
 * rebinds them on every screen render.
 */
class VoicePlaybackViews(
    val rvMessages: () -> RecyclerView?,
    val etComposeInput: () -> EditText?,
    val messageAdapter: () -> MessageAdapter?,
)

/**
 * Voice/audio message playback: play/pause/resume toggle (pause keeps
 * the position, the next tap resumes where it left off), the focused
 * row lookup for `4`/`6` seeking, and seek with a spoken position
 * announcement. Extracted verbatim from `MainActivity` (CODE-01
 * slice 26). The player and read-aloud holder arrive as lambdas
 * because both are only ready after `onCreate` wiring.
 */
class VoicePlaybackFlow(
    private val activity: AppCompatActivity,
    private val voicePlayer: () -> VoicePlayer,
    private val readAloud: () -> ReadAloudDialogs,
    private val host: VoicePlaybackHost,
    private val views: VoicePlaybackViews,
) {
    private var activeVoiceMessageId: Long? = null

    fun handlePlayVoiceMessage(msg: MessageModel) {
        readAloud().stopTts()
        if (msg.isExpiredMedia) {
            host.showToast("Voice message expired", false)
            return
        }
        val path = msg.mediaFilePath
        if (path.isNullOrBlank() || !File(path).isFile) {
            host.withDownloadedMedia(msg) { ready ->
                if (host.activeChat()?.id == ready.chatId) handlePlayVoiceMessage(ready)
            }
            return
        }

        if (voicePlayer().isPlayingPath(path)) {
            // Pause keeps the position: the next tap resumes where it left
            // off instead of restarting the note from zero.
            voicePlayer().pause()
            views.messageAdapter()?.setPausedMessageId(msg.id)
            host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
        } else if (voicePlayer().isPausedPath(path)) {
            resumePausedVoiceMessage(msg)
        } else {
            startVoiceMessagePlayback(msg, path)
        }
    }

    /**
     * The focused voice/audio row for a `4`/`6` seek (phase110 step 1),
     * or null when no seek applies: not the conversation screen, the
     * compose box has focus (digits are T9 input while typing), focus
     * is not on a message row, the row is not voice/audio, or TTS is
     * reading the row aloud.
     */
    private fun focusedVoiceMessage(): MessageModel? {
        if (host.currentScreen() != Screen.CONVERSATION) return null
        if (views.etComposeInput()?.hasFocus() == true) return null
        val focused = activity.currentFocus ?: return null
        val vh = views.rvMessages()?.findContainingViewHolder(focused) ?: return null
        val msg = views.messageAdapter()?.getItemAt(vh.adapterPosition) ?: return null
        if (msg.mediaType != MediaType.VOICE && msg.mediaType != MediaType.AUDIO) return null
        if (readAloud().isReadingAloud(msg)) return null
        return msg
    }

    /**
     * Seek the focused voice/audio row by [deltaMs] (phase110 step 1).
     * Returns true when a seek ran; false leaves the key for the
     * compose engine, exactly as before. A held key repeats DOWN
     * events and scrubs, like the video player's `4`/`6`.
     */
    fun seekFocusedVoiceMessage(deltaMs: Int): Boolean {
        val msg = focusedVoiceMessage() ?: return false
        val path = msg.mediaFilePath ?: return false
        if (!voicePlayer().isPlayingPath(path) && !voicePlayer().isPausedPath(path)) return false
        val newPosition = voicePlayer().seekBy(deltaMs)
        if (newPosition < 0) return false
        val totalMs = msg.durationSeconds.coerceAtLeast(0) * 1000
        val positionText = formatElapsedTotal(newPosition, totalMs)
        val spoken = if (totalMs > 0) positionText.replace(" / ", " of ") else positionText.substringBefore(" / ")
        val direction = if (deltaMs < 0) "Back" else "Forward"
        activity.window?.decorView?.announceForAccessibility("$direction 5 seconds, $spoken")
        return true
    }

    /** Resume a paused note from its kept position; on failure clear the row. */
    private fun resumePausedVoiceMessage(msg: MessageModel) {
        val resumed = voicePlayer().resume()
        if (!resumed) {
            views.messageAdapter()?.setPlayingMessageId(null)
            views.messageAdapter()?.setPausedMessageId(null)
            host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
            host.showToast("Unable to play audio recording", true)
        } else {
            views.messageAdapter()?.setPlayingMessageId(msg.id, voicePlayer().currentSpeed)
            host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
        }
    }

    /** Play a voice note from the start (nothing paused for this path). */
    private fun startVoiceMessagePlayback(
        msg: MessageModel,
        path: String,
    ) {
        views.messageAdapter()?.setPlayingMessageId(msg.id, voicePlayer().currentSpeed)
        val success =
            voicePlayer().play(
                path = path,
                onProgress = { current, total ->
                    views.messageAdapter()?.setPlaybackProgress(msg.id, current, total)
                },
                onError = {
                    views.messageAdapter()?.setPlayingMessageId(null)
                    host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
                    host.showToast("Unable to play audio recording", true)
                },
                onCompletion = {
                    views.messageAdapter()?.setPlayingMessageId(null)
                    host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
                },
            )
        if (!success) {
            activeVoiceMessageId = null
            views.messageAdapter()?.setPlayingMessageId(null)
            host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
            host.showToast("Unable to play audio recording", true)
        } else {
            activeVoiceMessageId = msg.id
            if (msg.isViewOnce) {
                host.openMessageContent(msg.chatId, msg.id)
            }
            host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
        }
    }

    fun stopIfExpired(messages: List<MessageModel>) {
        val activeId = activeVoiceMessageId ?: return
        val current = messages.find { it.id == activeId }
        if (current == null || current.isExpiredMedia) {
            activeVoiceMessageId = null
            voicePlayer().stop()
            views.messageAdapter()?.setPlayingMessageId(null)
            views.messageAdapter()?.setPausedMessageId(null)
            val chat = host.activeChat()
            if (chat != null && current != null) {
                host.updateSoftkeysForFocusedMessage(chat, current)
            }
        }
    }
}
