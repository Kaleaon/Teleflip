package com.teleflip.app.ui

import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class PendingUndoAction {
    data class DeleteChat(
        val chatId: Long,
        val chatTitle: String,
        val chatType: ChatType,
        val isSecretChat: Boolean,
        val secretChatId: Int,
        val revoke: Boolean,
        val deleteForAllMembers: Boolean = false,
    ) : PendingUndoAction()

    data class ClearHistory(
        val chatId: Long,
        val chatTitle: String,
        val revoke: Boolean,
    ) : PendingUndoAction()

    data class ArchiveChat(
        val chatId: Long,
        val chatTitle: String,
        val wasPinned: Boolean = false,
    ) : PendingUndoAction()

    data class ArchiveChats(
        val chats: List<ArchiveChat>,
    ) : PendingUndoAction()

    data class DeleteFolder(
        val folderId: Int,
        val folderTitle: String,
    ) : PendingUndoAction()

    data class DeleteMessage(
        val chatId: Long,
        val messageId: Long,
    ) : PendingUndoAction()
}

data class PendingUndoState(
    val action: PendingUndoAction,
    val remainingSeconds: Int?,
) {
    val isManualMode: Boolean
        get() = remainingSeconds == null

    val bannerText: String
        get() {
            val seconds = remainingSeconds
            return when (action) {
                is PendingUndoAction.DeleteChat -> {
                    val verb = deleteChatVerb(action)
                    if (seconds != null) "$verb ${action.chatTitle} in ${seconds}s" else "$verb ${action.chatTitle}"
                }
                is PendingUndoAction.ClearHistory ->
                    if (seconds != null) {
                        "Clearing ${action.chatTitle} history in ${seconds}s"
                    } else {
                        "Clearing ${action.chatTitle} history"
                    }
                is PendingUndoAction.ArchiveChat ->
                    if (seconds != null) "Archived ${action.chatTitle} (${seconds}s)" else "Archived ${action.chatTitle}"
                is PendingUndoAction.ArchiveChats -> {
                    val count = action.chats.size
                    val chatWord = if (count == 1) "chat" else "chats"
                    if (seconds != null) "Archived $count $chatWord (${seconds}s)" else "Archived $count $chatWord"
                }
                is PendingUndoAction.DeleteFolder ->
                    if (seconds != null) {
                        "Deleting folder ${action.folderTitle} in ${seconds}s"
                    } else {
                        "Deleting folder ${action.folderTitle}"
                    }
                is PendingUndoAction.DeleteMessage ->
                    if (seconds != null) {
                        "Deleting message in ${seconds}s"
                    } else {
                        "Deleting message"
                    }
            }
        }

    val undoSoftkeyLabel: String
        get() = if (remainingSeconds != null) "Undo (${remainingSeconds}s)" else "Undo"

    val initialAnnouncement: String
        get() =
            if (remainingSeconds != null) {
                "$bannerText. Undo available."
            } else {
                "$bannerText. Confirm or undo."
            }

    private fun deleteChatVerb(action: PendingUndoAction.DeleteChat): String =
        if ((action.chatType == ChatType.GROUP || action.chatType == ChatType.CHANNEL) && !action.deleteForAllMembers) {
            "Leaving"
        } else {
            "Deleting"
        }
}

class PendingActionUndoController(
    private val scope: CoroutineScope,
    private val onCommit: (PendingUndoAction) -> Unit,
    private val onUndo: (PendingUndoAction) -> Unit,
    private val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
    private val tickDelayMs: Long = DEFAULT_TICK_DELAY_MS,
    private val countdownSecondsProvider: () -> Int? = { countdownSeconds },
) {
    private val _state = MutableStateFlow<PendingUndoState?>(null)
    val state: StateFlow<PendingUndoState?> = _state.asStateFlow()

    private var countdownJob: Job? = null

    fun isChatHidden(chatId: Long): Boolean {
        val action = _state.value?.action
        return action is PendingUndoAction.DeleteChat && action.chatId == chatId
    }

    fun isHistoryHidden(chatId: Long): Boolean {
        val action = _state.value?.action
        return action is PendingUndoAction.ClearHistory && action.chatId == chatId
    }

    fun isFolderHidden(folderId: Int): Boolean {
        val action = _state.value?.action
        return action is PendingUndoAction.DeleteFolder && action.folderId == folderId
    }

    fun isMessageHidden(
        chatId: Long,
        messageId: Long,
    ): Boolean {
        val action = _state.value?.action
        return action is PendingUndoAction.DeleteMessage &&
            action.chatId == chatId &&
            action.messageId == messageId
    }

    fun hiddenMessageIdForChat(chatId: Long): Long? {
        val action = _state.value?.action
        return if (action is PendingUndoAction.DeleteMessage && action.chatId == chatId) {
            action.messageId
        } else {
            null
        }
    }

    fun hasPendingAction(): Boolean = _state.value != null

    fun schedule(action: PendingUndoAction) {
        commitPendingImmediately()

        val resolvedSeconds = countdownSecondsProvider()
        if (resolvedSeconds == null) {
            _state.value = PendingUndoState(action = action, remainingSeconds = null)
            return
        }

        val initialSeconds = resolvedSeconds.coerceAtLeast(1)
        _state.value = PendingUndoState(action = action, remainingSeconds = initialSeconds)

        countdownJob =
            scope.launch {
                for (remaining in (initialSeconds - 1) downTo 1) {
                    delay(tickDelayMs)
                    val current = _state.value
                    if (current?.action != action) return@launch
                    _state.value = current.copy(remainingSeconds = remaining)
                }
                delay(tickDelayMs)
                val current = _state.value
                if (current?.action == action) {
                    _state.value = null
                    countdownJob = null
                    onCommit(action)
                }
            }
    }

    fun undo(): PendingUndoAction? {
        val current = _state.value ?: return null
        countdownJob?.cancel()
        countdownJob = null
        _state.value = null
        onUndo(current.action)
        return current.action
    }

    fun commitPendingImmediately(): PendingUndoAction? {
        val current = _state.value ?: return null
        countdownJob?.cancel()
        countdownJob = null
        _state.value = null
        onCommit(current.action)
        return current.action
    }

    companion object {
        const val DEFAULT_COUNTDOWN_SECONDS = 5
        const val DEFAULT_TICK_DELAY_MS = 1_000L
    }
}
