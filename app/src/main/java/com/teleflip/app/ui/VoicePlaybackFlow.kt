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

    fun focusMessageAt(position: Int)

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
 * the position, the next tap resumes where it left off), sequential
 * auto-advance across consecutive voice/audio rows, the focused row
 * lookup for `4`/`6` seeking, and seek with a spoken position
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
    private var playbackGeneration: Long = 0L
    private var downloadGeneration: Long = 0L

    /**
     * Invalidate pending async downloads and active completion callbacks
     * (called when leaving the conversation screen so late callbacks
     * never start playback in the background or after re-entering).
     */
    internal fun cancelPendingPlayback() {
        activeVoiceMessageId = null
        playbackGeneration++
        downloadGeneration++
    }

    fun handlePlayVoiceMessage(msg: MessageModel) {
        readAloud().stopTts()
        if (msg.isExpiredMedia) {
            host.showToast("Voice message expired", false)
            return
        }
        val path = msg.mediaFilePath
        if (!hasLocalMediaFile(path)) {
            val playGen = ++playbackGeneration
            val dlGen = ++downloadGeneration
            host.withDownloadedMedia(msg) { ready ->
                val readyPath = ready.mediaFilePath
                if (isDownloadStillValid(playGen, dlGen, ready.chatId) && hasLocalMediaFile(readyPath)) {
                    playOrToggleReady(ready, requireNotNull(readyPath))
                }
            }
            return
        }

        playOrToggleReady(msg, requireNotNull(path))
    }

    private fun playOrToggleReady(
        msg: MessageModel,
        path: String,
    ) {
        if (voicePlayer().isPlayingPath(path)) {
            // Pause keeps the position: the next tap resumes where it left
            // off instead of restarting the note from zero. Bump downloadGen
            // to cancel any stale async download without invalidating the
            // paused track's own completion listener after a future resume.
            downloadGeneration++
            voicePlayer().pause()
            views.messageAdapter()?.setPausedMessageId(msg.id)
            host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
        } else if (voicePlayer().isPausedPath(path)) {
            downloadGeneration++
            resumePausedVoiceMessage(msg)
        } else {
            val generation = ++playbackGeneration
            downloadGeneration++
            startVoiceMessagePlayback(msg, path, generation, forceSoftkeyUpdate = true)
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
        generation: Long,
        forceSoftkeyUpdate: Boolean,
    ) {
        views.messageAdapter()?.setPlayingMessageId(msg.id, voicePlayer().currentSpeed)
        val success =
            voicePlayer().play(
                path = path,
                onProgress = { current, total ->
                    views.messageAdapter()?.setPlaybackProgress(msg.id, current, total)
                },
                onError = {
                    if (generation == playbackGeneration) {
                        activeVoiceMessageId = null
                        views.messageAdapter()?.setPlayingMessageId(null)
                        refreshSoftkeysIfFocused(msg, force = false)
                        host.showToast("Unable to play audio recording", true)
                    }
                },
                onCompletion = {
                    handlePlaybackCompletion(msg, generation)
                },
            )
        if (!success) {
            activeVoiceMessageId = null
            views.messageAdapter()?.setPlayingMessageId(null)
            refreshSoftkeysIfFocused(msg, force = forceSoftkeyUpdate)
            host.showToast("Unable to play audio recording", true)
        } else {
            activeVoiceMessageId = msg.id
            if (msg.isViewOnce) {
                host.openMessageContent(msg.chatId, msg.id)
            }
            refreshSoftkeysIfFocused(msg, force = forceSoftkeyUpdate)
        }
    }

    fun stopIfExpired(messages: List<MessageModel>) {
        val activeId = activeVoiceMessageId ?: return
        val current = messages.find { it.id == activeId }
        if (current == null || current.isExpiredMedia) {
            activeVoiceMessageId = null
            playbackGeneration++
            downloadGeneration++
            voicePlayer().stop()
            views.messageAdapter()?.setPlayingMessageId(null)
            views.messageAdapter()?.setPausedMessageId(null)
            val chat = host.activeChat()
            if (chat != null && current != null) {
                host.updateSoftkeysForFocusedMessage(chat, current)
            }
        }
    }

    private fun handlePlaybackCompletion(
        completedMsg: MessageModel,
        generation: Long,
    ) {
        if (generation != playbackGeneration) return
        activeVoiceMessageId = null
        views.messageAdapter()?.setPlayingMessageId(null)
        val nextTarget =
            if (isInActiveChat(completedMsg.chatId)) {
                findNextPlayableMessage(completedMsg)
            } else {
                null
            }
        if (nextTarget == null) {
            refreshSoftkeysIfFocused(completedMsg, force = false)
        } else {
            advanceToNextVoiceMessage(completedMsg, nextTarget.first, nextTarget.second, generation)
        }
    }

    private fun advanceToNextVoiceMessage(
        completedMsg: MessageModel,
        nextMsg: MessageModel,
        nextPos: Int,
        generation: Long,
    ) {
        val localPath = nextMsg.mediaFilePath
        if (hasLocalMediaFile(localPath)) {
            startAutoAdvancedTrack(completedMsg, nextMsg, requireNotNull(localPath), nextPos, generation)
        } else {
            refreshSoftkeysIfFocused(completedMsg, force = false)
            val dlGen = ++downloadGeneration
            host.withDownloadedMedia(nextMsg) { ready ->
                val readyPath = ready.mediaFilePath
                if (isDownloadStillValid(generation, dlGen, ready.chatId) && hasLocalMediaFile(readyPath)) {
                    val adapterPos = views.messageAdapter()?.getPositionForMessageId(ready.id) ?: -1
                    val targetPos = if (adapterPos >= 0) adapterPos else nextPos
                    startAutoAdvancedTrack(completedMsg, ready, requireNotNull(readyPath), targetPos, generation)
                }
            }
        }
    }

    private fun startAutoAdvancedTrack(
        completedMsg: MessageModel,
        nextMsg: MessageModel,
        nextPath: String,
        nextPos: Int,
        generation: Long,
    ) {
        val movedFocus = isMessageRowFocused(completedMsg.id)
        if (movedFocus) {
            host.focusMessageAt(nextPos)
        }
        startVoiceMessagePlayback(nextMsg, nextPath, generation, forceSoftkeyUpdate = movedFocus)
    }

    private fun findNextPlayableMessage(completedMsg: MessageModel): Pair<MessageModel, Int>? {
        val adapter = views.messageAdapter() ?: return null
        val currentPos = adapter.getPositionForMessageId(completedMsg.id)
        val nextPos = currentPos + 1
        val nextMsg = if (currentPos >= 0) adapter.getItemAt(nextPos) else null
        return if (nextMsg != null && isEligibleAutoAdvanceTarget(completedMsg.chatId, nextMsg)) {
            nextMsg to nextPos
        } else {
            null
        }
    }

    private fun isEligibleAutoAdvanceTarget(
        chatId: Long,
        candidate: MessageModel,
    ): Boolean {
        val isVoiceOrAudio = candidate.mediaType == MediaType.VOICE || candidate.mediaType == MediaType.AUDIO
        val hasSource = hasLocalMediaFile(candidate.mediaFilePath) || candidate.mediaFileId > 0
        return candidate.chatId == chatId && isVoiceOrAudio && hasSource && !candidate.isViewOnce && !candidate.isExpiredMedia
    }

    private fun isMessageRowFocused(messageId: Long): Boolean {
        val focused = if (isConversationRowFocusAllowed()) activity.currentFocus else null
        val vh = focused?.let { views.rvMessages()?.findContainingViewHolder(it) }
        val focusedMsg = vh?.let { views.messageAdapter()?.getItemAt(it.adapterPosition) }
        return focusedMsg?.id == messageId
    }

    private fun isConversationRowFocusAllowed(): Boolean = host.currentScreen() == Screen.CONVERSATION && views.etComposeInput()?.hasFocus() != true

    private fun refreshSoftkeysIfFocused(
        msg: MessageModel,
        force: Boolean,
    ) {
        val chat = host.activeChat()
        if (chat != null && (force || shouldUpdateSoftkeysFor(msg.id))) {
            host.updateSoftkeysForFocusedMessage(chat, msg)
        }
    }

    private fun shouldUpdateSoftkeysFor(messageId: Long): Boolean {
        if (views.etComposeInput()?.hasFocus() == true) return false
        val focused = activity.currentFocus ?: return true
        val vh = views.rvMessages()?.findContainingViewHolder(focused)
        val focusedMsg = vh?.let { views.messageAdapter()?.getItemAt(it.adapterPosition) }
        return focusedMsg?.id == messageId
    }

    private fun isDownloadStillValid(
        playGen: Long,
        dlGen: Long,
        chatId: Long,
    ): Boolean = playGen == playbackGeneration && dlGen == downloadGeneration && isInActiveChat(chatId)

    private fun isInActiveChat(chatId: Long): Boolean = host.currentScreen() == Screen.CONVERSATION && host.activeChat()?.id == chatId

    private fun hasLocalMediaFile(path: String?): Boolean = !path.isNullOrBlank() && File(path).isFile
}
