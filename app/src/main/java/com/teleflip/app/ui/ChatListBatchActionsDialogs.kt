package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/**
 * Batch triage actions submenu (Pin/Unpin, Mute/Unmute, Mark Read/Unread,
 * Archive/Unarchive with batch undo, Assign to Folder, Delete/Leave with confirmation)
 * invoked from Left Softkey ("Actions") while inline chat-list selection mode is active.
 */
class ChatListBatchActionsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val activeChatListTarget: () -> ChatListTarget,
    private val archiveOrUnarchiveChats: (List<ChatModel>) -> Unit,
    private val exitSelectionMode: () -> Unit,
) {
    fun showBatchActionsMenu(selectedChats: List<ChatModel>) {
        commitInputEngines()
        if (selectedChats.isEmpty()) {
            notify("Select at least one chat first", true)
            return
        }
        val target = activeChatListTarget()
        val actionState = ChatListSelectionPolicy.batchActionState(selectedChats, target)
        val options =
            listOf(
                MenuOption(1, actionState.pinLabel) {
                    runBatchPin(selectedChats, target, actionState.shouldPin)
                },
                MenuOption(2, actionState.muteLabel) {
                    runBatchMute(selectedChats, actionState.shouldMute)
                },
                MenuOption(3, actionState.readUnreadLabel) {
                    runBatchReadUnread(selectedChats, actionState.shouldMarkRead)
                },
                MenuOption(4, actionState.archiveLabel) {
                    archiveOrUnarchiveChats(selectedChats)
                    exitSelectionMode()
                },
                MenuOption(5, actionState.folderLabel) {
                    showBatchAssignFolderMenu(selectedChats)
                },
                MenuOption(6, actionState.deleteLabel, isDestructive = true) {
                    showBatchDeleteConfirmation(selectedChats)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "Actions (${selectedChats.size} selected)",
            options = options,
        ).show()
    }

    private fun runBatchPin(
        selectedChats: List<ChatModel>,
        target: ChatListTarget,
        pin: Boolean,
    ) {
        val targets =
            selectedChats
                .filter { ChatListSelectionPolicy.isPinnedInTarget(it, target) != pin }
                .map { it.id }
        exitSelectionMode()
        if (targets.isEmpty()) return
        telegramManager.setChatsPinned(targets, pin = pin, chatList = target) { succeeded, failed, firstError ->
            val msg =
                ChatListSelectionPolicy.formatBatchResult(
                    pastTenseVerb = if (pin) "Pinned" else "Unpinned",
                    presentVerb = if (pin) "pin" else "unpin",
                    succeeded = succeeded,
                    failed = failed,
                    firstError = firstError,
                )
            notify(msg, failed > 0 && succeeded == 0)
        }
    }

    private fun runBatchMute(
        selectedChats: List<ChatModel>,
        mute: Boolean,
    ) {
        val muteFor = if (mute) TelegramManager.DEFAULT_MUTE_DURATION_SECONDS else 0
        val chatIds = selectedChats.map { it.id }
        exitSelectionMode()
        telegramManager.setChatsNotificationMute(chatIds, muteFor) { succeeded, failed ->
            val msg =
                ChatListSelectionPolicy.formatBatchResult(
                    pastTenseVerb = if (mute) "Muted" else "Unmuted",
                    presentVerb = if (mute) "mute" else "unmute",
                    succeeded = succeeded,
                    failed = failed,
                )
            notify(msg, failed > 0 && succeeded == 0)
        }
    }

    private fun runBatchReadUnread(
        selectedChats: List<ChatModel>,
        markRead: Boolean,
    ) {
        val chatIds = selectedChats.map { it.id }
        if (markRead) {
            val count = telegramManager.markChatsAsRead(chatIds)
            exitSelectionMode()
            val chatWord = if (count == 1) "chat" else "chats"
            notify("Marked $count $chatWord as read", false)
        } else {
            val count = telegramManager.markChatsAsUnread(chatIds)
            exitSelectionMode()
            val chatWord = if (count == 1) "chat" else "chats"
            notify("Marked $count $chatWord as unread", false)
        }
    }

    private fun showBatchAssignFolderMenu(selectedChats: List<ChatModel>) {
        val folders = telegramManager.chatFolders.value
        if (folders.isEmpty()) {
            notify("No chat folders available", true)
            return
        }
        val folderChatIdsMap = telegramManager.folderChatIds.value
        val chatIds = selectedChats.map { it.id }
        val options =
            folders.mapIndexed { index, folder ->
                val serverIds = folderChatIdsMap[folder.id].orEmpty()
                val memberCount =
                    selectedChats.count { chat ->
                        ChatFolderPolicy.isChatInFolder(chat, folder, serverIds)
                    }
                val allInFolder = memberCount == selectedChats.size
                val prefix =
                    when {
                        allInFolder -> "✓ "
                        memberCount > 0 -> "◐ "
                        else -> ""
                    }
                MenuOption(index + 1, UiText.resource(R.string.menu_chat_list_batch_folder_option, prefix, folder.title)) {
                    val include = !allInFolder
                    telegramManager.setChatsInFolder(chatIds, folder.id, include = include) { ok, err ->
                        if (ok) {
                            exitSelectionMode()
                            val verb = if (include) "Added" else "Removed"
                            val prep = if (include) "to" else "from"
                            val chatWord = if (chatIds.size == 1) "chat" else "chats"
                            notify("$verb ${chatIds.size} $chatWord $prep '${folder.title}'", false)
                        } else {
                            notify(err ?: "Could not update folder", true)
                        }
                    }
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = "Assign ${selectedChats.size} chats to Folder",
            options = options,
            onCancel = { showBatchActionsMenu(selectedChats) },
        ).show()
    }

    private fun showBatchDeleteConfirmation(selectedChats: List<ChatModel>) {
        val spec = ChatListSelectionPolicy.buildBatchDeleteSpec(selectedChats)
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = { scope ->
                exitSelectionMode()
                telegramManager.deleteChats(selectedChats, revoke = scope.revoke) { succeeded, failed, firstError ->
                    val msg =
                        ChatListSelectionPolicy.formatBatchResult(
                            pastTenseVerb = "Removed",
                            presentVerb = "remove",
                            succeeded = succeeded,
                            failed = failed,
                            firstError = firstError,
                        )
                    notify(msg, failed > 0 && succeeded == 0)
                }
            },
        ).show()
    }
}
