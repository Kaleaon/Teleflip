package com.teleflip.app.ui

import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.media.PlayerState
import com.teleflip.app.media.VoiceOutputRoute
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.formatElapsedTotal
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.FallbackMediaResolver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    fun messagesForChat(chatId: Long): List<MessageModel> = emptyList()

    fun onAudioPlaybackStateChanged(state: ActiveAudioPlaybackState?) {}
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
    private var activeVoiceMessage: MessageModel? = null
    var activePlaybackState: ActiveAudioPlaybackState? = null
        private set

    internal var playbackScopeProvider: () -> CoroutineScope = { activity.lifecycleScope }
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private var playbackJob: Job? = null
    private var playbackGeneration: Long = 0L
    private var downloadGeneration: Long = 0L
    private var routeListenerAttached: Boolean = false

    private fun ensureRouteListenerAttached() {
        if (routeListenerAttached) return
        routeListenerAttached = true
        voicePlayer().setOnOutputRouteChangedListener { route ->
            activity.runOnUiThread {
                handleOutputRouteChanged(route)
            }
        }
    }

    private fun handleOutputRouteChanged(route: VoiceOutputRoute) {
        val state = activePlaybackState ?: return
        if (state.outputRoute == route) return
        updateActiveState(state.copy(outputRoute = route))
        if (isInActiveChat(state.chatId)) {
            views.messageAdapter()?.setOutputRoute(route)
        }
        announceOutputRoute(activity, route)
    }

    /**
     * Invalidate pending async downloads when leaving the conversation screen
     * without clearing active playback metadata or bumping [playbackGeneration],
     * so background playback, completion callbacks, and sequential auto-advance
     * keep working across screens.
     */
    internal fun cancelPendingPlayback() {
        if (activeVoiceMessageId == null) {
            playbackJob?.cancel()
            playbackJob = null
        }
        downloadGeneration++
    }

    fun syncToMessageAdapter(
        chatId: Long,
        adapter: MessageAdapter,
    ) = syncPlaybackStateToAdapter(activePlaybackState, chatId, adapter)

    fun toggleActivePlayback() {
        val state = activePlaybackState ?: return
        val msg = activeVoiceMessage
        if (!state.isPaused && voicePlayer().isPlayingPath(state.filePath)) {
            downloadGeneration++
            voicePlayer().pause()
            updateActiveState(state.copy(isPaused = true))
            if (isInActiveChat(state.chatId)) {
                views.messageAdapter()?.setPausedMessageId(state.messageId)
                if (msg != null) {
                    host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
                }
            }
            return
        }
        if (state.isPaused && voicePlayer().isPausedPath(state.filePath)) {
            downloadGeneration++
            if (msg != null) {
                resumePausedVoiceMessage(msg)
            } else {
                val resumed = voicePlayer().resume()
                if (resumed) {
                    updateActiveState(state.copy(isPaused = false, speed = voicePlayer().currentSpeed))
                } else {
                    clearActivePlaybackState()
                    host.showToast("Unable to play audio recording", true)
                }
            }
        }
    }

    fun stopActivePlayback() {
        val previous = activePlaybackState
        val previousMsg = activeVoiceMessage
        playbackJob?.cancel()
        playbackJob = null
        playbackGeneration++
        downloadGeneration++
        voicePlayer().stop()
        clearActivePlaybackState()
        if (previous != null && isInActiveChat(previous.chatId)) {
            views.messageAdapter()?.setPlayingMessageId(null)
            views.messageAdapter()?.setPausedMessageId(null)
            previousMsg?.let { msg ->
                host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
            }
        }
    }

    fun seekActivePlayback(deltaMs: Int): Boolean {
        val state = activePlaybackState ?: return false
        val newPosition = voicePlayer().seekBy(deltaMs)
        if (newPosition < 0) return false
        val totalMs = state.durationMs
        updateActiveState(state.copy(elapsedMs = newPosition))
        if (isInActiveChat(state.chatId)) {
            views.messageAdapter()?.setPlaybackProgress(state.messageId, newPosition, totalMs)
        }
        announceSeekPosition(activity, deltaMs, newPosition, totalMs)
        return true
    }

    fun cycleActivePlaybackSpeed(): Float? {
        activePlaybackState ?: return null
        val newSpeed = voicePlayer().cyclePlaybackSpeed()
        syncSpeed(newSpeed)
        val badge = AudioMiniPlayerFormatter.speedBadge(newSpeed) ?: "1x"
        AccessibilityAnnouncer.announce(activity.window?.decorView, "Playback speed $badge")
        return newSpeed
    }

    fun syncSpeed(speed: Float) {
        val state = activePlaybackState ?: return
        updateActiveState(state.copy(speed = speed))
        if (isInActiveChat(state.chatId)) {
            views.messageAdapter()?.setPlaybackSpeed(speed)
        }
    }

    fun toggleActiveVoiceOutputRoute(): Boolean {
        val state = activePlaybackState ?: return false
        ensureRouteListenerAttached()
        val player = voicePlayer()
        if (!player.isActivePath(state.filePath)) return false
        if (isExternalHeadsetBlockingEarpiece(player)) {
            notifyExternalHeadsetActive(activity, host)
            return true
        }
        val previousRoute = resolveActiveOutputRoute(player)
        val switched = player.toggleOutputRoute()
        val newRoute = resolveActiveOutputRoute(player)
        if (switched && newRoute != previousRoute) {
            updateActiveState(state.copy(outputRoute = newRoute))
            if (isInActiveChat(state.chatId)) views.messageAdapter()?.setOutputRoute(newRoute)
            announceOutputRoute(activity, newRoute)
        }
        return switched
    }

    fun toggleFocusedOrActiveVoiceOutputRoute(): Boolean = toggleActiveVoiceOutputRoute()

    fun toggleOutputRouteForMessage(msg: MessageModel) {
        val player = voicePlayer()
        val path = msg.mediaFilePath
        if (path != null && player.isActivePath(path)) {
            toggleActiveVoiceOutputRoute()
            return
        }
        if (isExternalHeadsetBlockingEarpiece(player)) {
            notifyExternalHeadsetActive(activity, host)
            return
        }
        pendingInitialRoute = toggledTargetRoute(player)
        handlePlayVoiceMessage(msg)
    }

    private var pendingInitialRoute: VoiceOutputRoute? = null

    fun handlePlayVoiceMessage(msg: MessageModel) {
        readAloud().stopTts()
        if (msg.isExpiredMedia) {
            host.showToast("Voice message expired", false)
            return
        }
        playbackJob?.cancel()
        val path = msg.mediaFilePath
        if (path.isNullOrBlank()) {
            val playGen = ++playbackGeneration
            val dlGen = ++downloadGeneration
            host.withDownloadedMedia(msg) { ready ->
                val readyPath = ready.mediaFilePath
                if (isDownloadStillValid(playGen, dlGen, ready.chatId) && !readyPath.isNullOrBlank()) {
                    playOrToggleReady(ready, readyPath)
                }
            }
            return
        }

        playOrToggleReady(msg, path)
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
            activePlaybackState?.let { updateActiveState(it.copy(isPaused = true)) }
            views.messageAdapter()?.setPausedMessageId(msg.id)
            host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
            return
        }
        if (voicePlayer().isPausedPath(path)) {
            downloadGeneration++
            resumePausedVoiceMessage(msg)
            return
        }

        val generation = ++playbackGeneration
        val dlGen = ++downloadGeneration
        playbackJob?.cancel()
        playbackJob =
            playbackScopeProvider().launch {
                val (resolvedPath, exists) = resolveLocalAudioPath(path)
                if (!isActive || !isActivityReadyForPlayback() || generation != playbackGeneration) {
                    return@launch
                }
                if (!exists) {
                    host.withDownloadedMedia(msg) { ready ->
                        val readyPath = ready.mediaFilePath
                        if (isDownloadStillValid(generation, dlGen, ready.chatId) && !readyPath.isNullOrBlank()) {
                            playOrToggleReady(ready, readyPath)
                        }
                    }
                    return@launch
                }
                startVoiceMessagePlayback(
                    msg = msg,
                    originalPath = path,
                    resolvedPath = resolvedPath,
                    fileExists = true,
                    generation = generation,
                    forceSoftkeyUpdate = true,
                )
            }
    }

    private suspend fun resolveLocalAudioPath(path: String): Pair<String, Boolean> =
        withContext(ioDispatcher) {
            val resolved = FallbackMediaResolver.resolvePathAsync(activity, path) ?: path
            val file = File(resolved)
            resolved to (file.isFile && file.exists())
        }

    private fun isActivityReadyForPlayback(): Boolean {
        val lifecycle: Lifecycle? = activity.lifecycle
        return !activity.isDestroyed &&
            !activity.isFinishing &&
            (lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true)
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
        activePlaybackState?.takeIf { it.messageId == msg.id }?.let {
            updateActiveState(it.copy(elapsedMs = newPosition, durationMs = if (it.durationMs > 0) it.durationMs else totalMs))
        }
        announceSeekPosition(activity, deltaMs, newPosition, totalMs)
        return true
    }

    /**
     * Toggle pause/resume on the focused voice/audio row when it is
     * actively playing or paused (keypad `5` shortcut). Returns true
     * when a toggle ran; false leaves the key for the compose engine.
     */
    fun toggleFocusedVoiceMessage(): Boolean {
        val msg = focusedVoiceMessage() ?: return false
        val path = msg.mediaFilePath ?: return false
        if (!voicePlayer().isPlayingPath(path) && !voicePlayer().isPausedPath(path)) return false
        handlePlayVoiceMessage(msg)
        return true
    }

    /** Resume a paused note from its kept position; on failure clear the row. */
    private fun resumePausedVoiceMessage(msg: MessageModel) {
        val resumed = voicePlayer().resume()
        if (!resumed) {
            clearActivePlaybackState()
            if (isInActiveChat(msg.chatId)) {
                views.messageAdapter()?.setPlayingMessageId(null)
                views.messageAdapter()?.setPausedMessageId(null)
                host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
            }
            host.showToast("Unable to play audio recording", true)
        } else {
            val speed = voicePlayer().currentSpeed
            activePlaybackState?.let { updateActiveState(it.copy(isPaused = false, speed = speed)) }
            if (isInActiveChat(msg.chatId)) {
                views.messageAdapter()?.setPlayingMessageId(msg.id, speed)
                host.activeChat()?.let { host.updateSoftkeysForFocusedMessage(it, msg) }
            }
        }
    }

    /** Play a voice note from the start (nothing paused for this path). */
    @Suppress("LongParameterList")
    private fun startVoiceMessagePlayback(
        msg: MessageModel,
        originalPath: String,
        resolvedPath: String,
        fileExists: Boolean,
        generation: Long,
        forceSoftkeyUpdate: Boolean,
    ) {
        ensureRouteListenerAttached()
        val initialRoute = pendingInitialRoute ?: VoiceOutputRoute.SPEAKER
        pendingInitialRoute = null
        val initialSpeed = voicePlayer().currentSpeed
        if (isInActiveChat(msg.chatId)) {
            views.messageAdapter()?.setPlayingMessageId(msg.id, initialSpeed)
            views.messageAdapter()?.setOutputRoute(initialRoute)
        }
        if (initialRoute != VoiceOutputRoute.SPEAKER) {
            voicePlayer().setNextPlaybackRoute(initialRoute)
        }
        val success =
            voicePlayer().playResolved(
                originalPath = originalPath,
                resolvedPath = resolvedPath,
                fileExists = fileExists,
                onProgress = { current, total ->
                    if (generation == playbackGeneration) {
                        activePlaybackState?.takeIf { it.messageId == msg.id }?.let {
                            val resolvedTotal = if (total > 0) total else it.durationMs
                            updateActiveState(it.copy(elapsedMs = current, durationMs = resolvedTotal))
                        }
                        if (isInActiveChat(msg.chatId)) {
                            views.messageAdapter()?.setPlaybackProgress(msg.id, current, total)
                        }
                    }
                },
                onStateChanged = { playerState ->
                    handlePlayerStateChanged(msg, generation, playerState)
                },
                onError = {
                    if (generation == playbackGeneration) {
                        clearActivePlaybackState()
                        if (isInActiveChat(msg.chatId)) {
                            views.messageAdapter()?.setPlayingMessageId(null)
                            refreshSoftkeysIfFocused(msg, force = false)
                        }
                        host.showToast("Unable to play audio recording", true)
                    }
                },
                onCompletion = {
                    handlePlaybackCompletion(msg, generation)
                },
            )
        if (!success) {
            clearActivePlaybackState()
            notifyPlaybackStartFailure(isInActiveChat(msg.chatId), views, host) {
                refreshSoftkeysIfFocused(msg, force = forceSoftkeyUpdate)
            }
        } else {
            handlePlaybackStartSuccess(msg, originalPath, initialSpeed, forceSoftkeyUpdate)
        }
    }

    private fun handlePlaybackStartSuccess(
        msg: MessageModel,
        originalPath: String,
        initialSpeed: Float,
        forceSoftkeyUpdate: Boolean,
    ) {
        val activeRoute = resolveActiveOutputRoute(voicePlayer())
        activeVoiceMessageId = msg.id
        activeVoiceMessage = msg
        updateActiveState(
            buildActivePlaybackState(
                msg = msg,
                originalPath = originalPath,
                speed = initialSpeed,
                outputRoute = activeRoute,
                activeChat = host.activeChat(),
                previousState = activePlaybackState,
            ),
        )
        if (activeRoute == VoiceOutputRoute.EARPIECE) {
            announceOutputRoute(activity, activeRoute)
        }
        if (msg.isViewOnce) host.openMessageContent(msg.chatId, msg.id)
        if (isInActiveChat(msg.chatId)) {
            views.messageAdapter()?.setOutputRoute(activeRoute)
            refreshSoftkeysIfFocused(msg, force = forceSoftkeyUpdate)
        }
    }

    private fun handlePlayerStateChanged(
        msg: MessageModel,
        generation: Long,
        playerState: PlayerState,
    ) {
        if (generation != playbackGeneration) return
        val current = activePlaybackState?.takeIf { it.messageId == msg.id } ?: return
        when (playerState) {
            PlayerState.PAUSED -> {
                if (!current.isPaused) {
                    updateActiveState(current.copy(isPaused = true))
                    if (isInActiveChat(msg.chatId)) {
                        views.messageAdapter()?.setPausedMessageId(msg.id)
                        refreshSoftkeysIfFocused(msg, force = false)
                    }
                }
            }
            PlayerState.PLAYING -> {
                val speed = voicePlayer().currentSpeed
                if (current.isPaused || current.speed != speed) {
                    updateActiveState(current.copy(isPaused = false, speed = speed))
                    if (isInActiveChat(msg.chatId)) {
                        views.messageAdapter()?.setPlayingMessageId(msg.id, speed)
                    }
                }
            }
            PlayerState.IDLE -> {
                clearActivePlaybackState()
                if (isInActiveChat(msg.chatId)) {
                    views.messageAdapter()?.setPlayingMessageId(null)
                    views.messageAdapter()?.setPausedMessageId(null)
                    refreshSoftkeysIfFocused(msg, force = false)
                }
            }
            PlayerState.COMPLETED,
            PlayerState.ERROR,
            -> Unit
        }
    }

    private fun updateActiveState(state: ActiveAudioPlaybackState?) {
        activePlaybackState = state
        host.onAudioPlaybackStateChanged(state)
    }

    private fun clearActivePlaybackState() {
        activeVoiceMessageId = null
        activeVoiceMessage = null
        updateActiveState(null)
    }

    fun stopIfExpired(messages: List<MessageModel>) {
        val activeId = activeVoiceMessageId ?: return
        val current = messages.find { it.id == activeId }
        if (current != null && !current.isExpiredMedia) return
        playbackJob?.cancel()
        playbackJob = null
        playbackGeneration++
        downloadGeneration++
        voicePlayer().stop()
        clearActivePlaybackState()
        resetExpiredPlaybackUi(current, views, host)
    }

    private fun handlePlaybackCompletion(
        completedMsg: MessageModel,
        generation: Long,
    ) {
        if (generation != playbackGeneration) return
        val previousChatTitle = activePlaybackState?.takeIf { it.chatId == completedMsg.chatId }?.chatTitle
        activeVoiceMessageId = null
        activeVoiceMessage = null
        if (isInActiveChat(completedMsg.chatId)) {
            views.messageAdapter()?.setPlayingMessageId(null)
        }
        val nextTarget = findNextPlayableMessage(completedMsg)
        if (nextTarget == null) {
            updateActiveState(null)
            if (isInActiveChat(completedMsg.chatId)) {
                refreshSoftkeysIfFocused(completedMsg, force = false)
            }
        } else {
            if (previousChatTitle != null && activePlaybackState == null) {
                activePlaybackState =
                    ActiveAudioPlaybackState(
                        chatId = completedMsg.chatId,
                        chatTitle = previousChatTitle,
                        senderLabel = completedMsg.senderName,
                        messageId = completedMsg.id,
                        filePath = completedMsg.mediaFilePath.orEmpty(),
                        mediaType = completedMsg.mediaType,
                    )
            }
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
        if (!localPath.isNullOrBlank()) {
            playbackJob?.cancel()
            playbackJob =
                playbackScopeProvider().launch {
                    val (resolvedPath, exists) = resolveLocalAudioPath(localPath)
                    if (!isActive || !isAutoAdvanceStillValid(generation, completedMsg.chatId)) {
                        return@launch
                    }
                    if (exists) {
                        startAutoAdvancedTrack(completedMsg, nextMsg, localPath, resolvedPath, nextPos, generation)
                    } else if (nextMsg.mediaFileId > 0) {
                        requestAutoAdvanceDownload(completedMsg, nextMsg, nextPos, generation)
                    } else {
                        updateActiveState(null)
                        if (isInActiveChat(completedMsg.chatId)) {
                            refreshSoftkeysIfFocused(completedMsg, force = false)
                        }
                    }
                }
        } else if (nextMsg.mediaFileId > 0) {
            requestAutoAdvanceDownload(completedMsg, nextMsg, nextPos, generation)
        } else {
            updateActiveState(null)
            if (isInActiveChat(completedMsg.chatId)) {
                refreshSoftkeysIfFocused(completedMsg, force = false)
            }
        }
    }

    private fun isAutoAdvanceStillValid(
        generation: Long,
        chatId: Long,
    ): Boolean =
        isActivityReadyForPlayback() &&
            generation == playbackGeneration &&
            (isInActiveChat(chatId) || host.messagesForChat(chatId).isNotEmpty())

    private fun requestAutoAdvanceDownload(
        completedMsg: MessageModel,
        nextMsg: MessageModel,
        nextPos: Int,
        generation: Long,
    ) {
        if (isInActiveChat(completedMsg.chatId)) {
            refreshSoftkeysIfFocused(completedMsg, force = false)
        }
        val dlGen = ++downloadGeneration
        host.withDownloadedMedia(nextMsg) { ready ->
            val readyPath = ready.mediaFilePath
            if (isAutoAdvanceDownloadStillValid(generation, dlGen, ready.chatId) && !readyPath.isNullOrBlank()) {
                playbackJob?.cancel()
                playbackJob =
                    playbackScopeProvider().launch {
                        val (resolvedPath, exists) = resolveLocalAudioPath(readyPath)
                        if (!isActive || !exists || !isActivityReadyForPlayback()) {
                            return@launch
                        }
                        if (!isAutoAdvanceDownloadStillValid(generation, dlGen, ready.chatId)) {
                            return@launch
                        }
                        val adapterPos =
                            if (isInActiveChat(ready.chatId)) {
                                views.messageAdapter()?.getPositionForMessageId(ready.id) ?: -1
                            } else {
                                -1
                            }
                        val targetPos = if (adapterPos >= 0) adapterPos else nextPos
                        startAutoAdvancedTrack(completedMsg, ready, readyPath, resolvedPath, targetPos, generation)
                    }
            }
        }
    }

    @Suppress("LongParameterList")
    private fun startAutoAdvancedTrack(
        completedMsg: MessageModel,
        nextMsg: MessageModel,
        originalPath: String,
        resolvedPath: String,
        nextPos: Int,
        generation: Long,
    ) {
        val movedFocus = isInActiveChat(completedMsg.chatId) && isMessageRowFocused(completedMsg.id)
        if (movedFocus && nextPos >= 0) {
            host.focusMessageAt(nextPos)
        }
        startVoiceMessagePlayback(
            msg = nextMsg,
            originalPath = originalPath,
            resolvedPath = resolvedPath,
            fileExists = true,
            generation = generation,
            forceSoftkeyUpdate = movedFocus,
        )
    }

    private fun findNextPlayableMessage(completedMsg: MessageModel): Pair<MessageModel, Int>? =
        findNextPlayableVoiceTarget(
            completedMsg = completedMsg,
            adapter = if (isInActiveChat(completedMsg.chatId)) views.messageAdapter() else null,
            chatMessages = host.messagesForChat(completedMsg.chatId),
        )

    private fun isMessageRowFocused(messageId: Long): Boolean {
        return isConversationMessageRowFocused(activity, host, views, messageId)
    }

    private fun refreshSoftkeysIfFocused(
        msg: MessageModel,
        force: Boolean,
    ) {
        val chat = host.activeChat()
        if (chat != null && (force || shouldRefreshSoftkeysForMessage(activity, views, msg.id))) {
            host.updateSoftkeysForFocusedMessage(chat, msg)
        }
    }

    private fun isDownloadStillValid(
        playGen: Long,
        dlGen: Long,
        chatId: Long,
    ): Boolean = playGen == playbackGeneration && dlGen == downloadGeneration && isInActiveChat(chatId)

    private fun isAutoAdvanceDownloadStillValid(
        playGen: Long,
        dlGen: Long,
        chatId: Long,
    ): Boolean =
        playGen == playbackGeneration &&
            dlGen == downloadGeneration &&
            (isInActiveChat(chatId) || host.messagesForChat(chatId).isNotEmpty())

    private fun isInActiveChat(chatId: Long): Boolean = host.currentScreen() == Screen.CONVERSATION && host.activeChat()?.id == chatId
}

private fun findNextPlayableVoiceTarget(
    completedMsg: MessageModel,
    adapter: MessageAdapter?,
    chatMessages: List<MessageModel>,
): Pair<MessageModel, Int>? {
    if (adapter != null) {
        val currentPos = adapter.getPositionForMessageId(completedMsg.id)
        val nextPos = currentPos + 1
        val nextMsg = if (currentPos >= 0) adapter.getItemAt(nextPos) else null
        return if (nextMsg != null && isEligibleAutoAdvanceTarget(completedMsg.chatId, nextMsg)) {
            nextMsg to nextPos
        } else {
            null
        }
    }
    val currentPos = chatMessages.indexOfFirst { it.id == completedMsg.id }
    val nextPos = currentPos + 1
    val nextMsg = if (currentPos >= 0) chatMessages.getOrNull(nextPos) else null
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
    val hasSource = !candidate.mediaFilePath.isNullOrBlank() || candidate.mediaFileId > 0
    val isAllowed = !candidate.isViewOnce && !candidate.isExpiredMedia
    return candidate.chatId == chatId && isVoiceOrAudio && hasSource && isAllowed
}

private fun resolveActiveOutputRoute(player: VoicePlayer): VoiceOutputRoute {
    return if (player.currentOutputRoute == VoiceOutputRoute.EARPIECE) {
        VoiceOutputRoute.EARPIECE
    } else {
        VoiceOutputRoute.SPEAKER
    }
}

private fun isExternalHeadsetBlockingEarpiece(player: VoicePlayer): Boolean {
    return resolveActiveOutputRoute(player) != VoiceOutputRoute.EARPIECE && player.isExternalAudioDeviceConnected()
}

private fun syncPlaybackStateToAdapter(
    state: ActiveAudioPlaybackState?,
    chatId: Long,
    adapter: MessageAdapter,
) {
    if (state == null || state.chatId != chatId) return
    if (state.isPaused) {
        adapter.setPausedMessageId(state.messageId)
        adapter.setPlaybackSpeed(state.speed)
    } else {
        adapter.setPlayingMessageId(state.messageId, state.speed)
    }
    adapter.setOutputRoute(state.outputRoute)
    if (state.durationMs > 0) {
        adapter.setPlaybackProgress(state.messageId, state.elapsedMs, state.durationMs)
    }
}

private fun isConversationMessageRowFocused(
    activity: AppCompatActivity,
    host: VoicePlaybackHost,
    views: VoicePlaybackViews,
    messageId: Long,
): Boolean {
    val allowed = host.currentScreen() == Screen.CONVERSATION && views.etComposeInput()?.hasFocus() != true
    val focused = if (allowed) activity.currentFocus else null
    val vh = focused?.let { views.rvMessages()?.findContainingViewHolder(it) }
    val focusedMsg = vh?.let { views.messageAdapter()?.getItemAt(it.adapterPosition) }
    return focusedMsg?.id == messageId
}

private fun shouldRefreshSoftkeysForMessage(
    activity: AppCompatActivity,
    views: VoicePlaybackViews,
    messageId: Long,
): Boolean {
    if (views.etComposeInput()?.hasFocus() == true) return false
    val focused = activity.currentFocus ?: return true
    val vh = views.rvMessages()?.findContainingViewHolder(focused)
    val focusedMsg = vh?.let { views.messageAdapter()?.getItemAt(it.adapterPosition) }
    return focusedMsg?.id == messageId
}

private fun toggledTargetRoute(player: VoicePlayer): VoiceOutputRoute {
    return if (resolveActiveOutputRoute(player) == VoiceOutputRoute.EARPIECE) {
        VoiceOutputRoute.SPEAKER
    } else {
        VoiceOutputRoute.EARPIECE
    }
}

private fun notifyPlaybackStartFailure(
    inActiveChat: Boolean,
    views: VoicePlaybackViews,
    host: VoicePlaybackHost,
    refreshSoftkeys: () -> Unit,
) {
    if (inActiveChat) {
        views.messageAdapter()?.setPlayingMessageId(null)
        refreshSoftkeys()
    }
    host.showToast("Unable to play audio recording", true)
}

private fun resetExpiredPlaybackUi(
    current: MessageModel?,
    views: VoicePlaybackViews,
    host: VoicePlaybackHost,
) {
    views.messageAdapter()?.setPlayingMessageId(null)
    views.messageAdapter()?.setPausedMessageId(null)
    val chat = host.activeChat()
    if (chat != null && current != null) {
        host.updateSoftkeysForFocusedMessage(chat, current)
    }
}

private fun notifyExternalHeadsetActive(
    activity: AppCompatActivity,
    host: VoicePlaybackHost,
) {
    val notice = activity.getString(R.string.voice_route_external_headset_active)
    host.showToast(notice, false)
    AccessibilityAnnouncer.announce(activity.window?.decorView, notice)
}

@Suppress("LongParameterList")
private fun buildActivePlaybackState(
    msg: MessageModel,
    originalPath: String,
    speed: Float,
    outputRoute: VoiceOutputRoute = VoiceOutputRoute.SPEAKER,
    activeChat: ChatModel?,
    previousState: ActiveAudioPlaybackState?,
): ActiveAudioPlaybackState {
    val chatTitle =
        activeChat?.takeIf { it.id == msg.chatId }?.title?.takeIf { it.isNotBlank() }
            ?: previousState?.takeIf { it.chatId == msg.chatId }?.chatTitle
            ?: msg.senderName.ifBlank { "Chat" }
    val senderLabel =
        if (msg.mediaType == MediaType.AUDIO && msg.mediaCaption.isNotBlank()) {
            msg.mediaCaption.lineSequence().firstOrNull()?.trim().orEmpty().ifBlank { msg.senderName.ifBlank { chatTitle } }
        } else {
            msg.senderName.ifBlank { chatTitle }
        }
    return ActiveAudioPlaybackState(
        chatId = msg.chatId,
        chatTitle = chatTitle,
        senderLabel = senderLabel,
        messageId = msg.id,
        filePath = originalPath,
        mediaType = msg.mediaType,
        elapsedMs = 0,
        durationMs = msg.durationSeconds.coerceAtLeast(0) * 1000,
        isPaused = false,
        speed = speed,
        outputRoute = outputRoute,
    )
}

private fun announceOutputRoute(
    activity: AppCompatActivity,
    route: VoiceOutputRoute,
) {
    val resId =
        if (route == VoiceOutputRoute.EARPIECE) {
            R.string.voice_route_announced_earpiece
        } else {
            R.string.voice_route_announced_speaker
        }
    AccessibilityAnnouncer.announce(activity.window?.decorView, activity.getString(resId))
}

private fun announceSeekPosition(
    activity: AppCompatActivity,
    deltaMs: Int,
    newPosition: Int,
    totalMs: Int,
) {
    val positionText = formatElapsedTotal(newPosition, totalMs)
    val spoken = if (totalMs > 0) positionText.replace(" / ", " of ") else positionText.substringBefore(" / ")
    val direction = if (deltaMs < 0) "Back" else "Forward"
    AccessibilityAnnouncer.announce(activity.window?.decorView, "$direction 5 seconds, $spoken")
}
