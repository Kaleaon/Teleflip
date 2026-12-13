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

    data class DeleteFolder(
        val folderId: Int,
        val folderTitle: String,
    ) : PendingUndoAction()
}

data class PendingUndoState(
    val action: PendingUndoAction,
    val remainingSeconds: Int,
) {
    val bannerText: String
        get() =
            when (action) {
                is PendingUndoAction.DeleteChat -> {
                    val verb =
                        if (action.chatType == ChatType.GROUP || action.chatType == ChatType.CHANNEL) {
                            if (action.deleteForAllMembers) "Deleting" else "Leaving"
                        } else {
                            "Deleting"
                        }
                    "$verb ${action.chatTitle} in ${remainingSeconds}s"
                }
                is PendingUndoAction.ClearHistory -> "Clearing ${action.chatTitle} history in ${remainingSeconds}s"
                is PendingUndoAction.ArchiveChat -> "Archived ${action.chatTitle} (${remainingSeconds}s)"
                is PendingUndoAction.DeleteFolder -> "Deleting folder ${action.folderTitle} in ${remainingSeconds}s"
            }

    val undoSoftkeyLabel: String
        get() = "Undo (${remainingSeconds}s)"

    val initialAnnouncement: String
        get() = "$bannerText. Press right softkey to undo."
}

class PendingActionUndoController(
    private val scope: CoroutineScope,
    private val onCommit: (PendingUndoAction) -> Unit,
    private val onUndo: (PendingUndoAction) -> Unit,
    private val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
    private val tickDelayMs: Long = DEFAULT_TICK_DELAY_MS,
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

    fun hasPendingAction(): Boolean = _state.value != null

    fun schedule(action: PendingUndoAction) {
        commitPendingImmediately()

        val initialSeconds = countdownSeconds.coerceAtLeast(1)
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
