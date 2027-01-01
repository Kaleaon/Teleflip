package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSelectPolicy
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager

/**
 * Multi-message selection modal picker and Left Softkey Actions submenu
 * (Forward selected, Copy Text, Save to Saved Messages, Delete selected).
 */
class MessageSelectionDialogs(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val apiProvider: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val forwardDialogsProvider: () -> ForwardSaveDialogs,
    private val shareMessages: (List<MessageModel>, () -> Unit) -> Unit = { _, _ -> },
) {
    fun show(
        chat: ChatModel,
        initialSelectedIds: Set<Long> = emptySet(),
    ) {
        val messages =
            manager.messages.value[chat.id].orEmpty().filter {
                it.status == MessageStatus.READ || it.status == MessageStatus.SENT
            }.takeLast(MAX_SELECTABLE_MESSAGES).reversed()
        if (messages.isEmpty()) {
            notify("Load messages before selecting", false)
            return
        }
        val selectableIds = messages.map { it.id }.toSet()
        val selected =
            linkedSetOf<Long>().apply {
                initialSelectedIds.filter { it in selectableIds }.forEach { add(it) }
            }
        val initialIndex = initialSelectedIds.firstOrNull()?.let { id -> messages.indexOfFirst { it.id == id } } ?: -1
        val initialPage = if (initialIndex >= 0) initialIndex / PAGE_SIZE else 0

        lateinit var dialog: OptionsMenuDialog

        fun pickerTitle(): String = "Select Messages • ${selected.size} selected"

        fun buildOptions(): List<MenuOption> =
            messages.mapIndexed { index, message ->
                val isSelected = message.id in selected
                MenuOption(
                    id = index + 1,
                    title = MessageSelectPolicy.rowTitle(message, isSelected),
                    subtitle = MessageSelectPolicy.rowSubtitle(message),
                ) {
                    if (!selected.add(message.id)) {
                        selected.remove(message.id)
                    }
                    dialog.updateOptions(
                        newOptions = buildOptions(),
                        newTitle = pickerTitle(),
                        preserveFocus = true,
                    )
                }
            }

        dialog =
            OptionsMenuDialog(
                context = activity,
                title = pickerTitle(),
                options = buildOptions(),
                initialPage = initialPage,
                dismissOnSelect = false,
                centerSoftkeyLabel = "Toggle",
                leftLabel = "Actions",
                onLeft = {
                    val selectedMessages = messages.filter { it.id in selected }
                    if (selectedMessages.isEmpty()) {
                        notify("Select some messages first", true)
                    } else {
                        showActionsMenu(chat, selectedMessages, dialog)
                    }
                },
            )
        dialog.show()
    }

    private fun showActionsMenu(
        chat: ChatModel,
        selectedMessages: List<MessageModel>,
        pickerDialog: OptionsMenuDialog,
    ) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_message_selection_dialogs_forward_selected)) {
                    forwardSelected(chat, selectedMessages, pickerDialog)
                },
                MenuOption(2, UiText.resource(R.string.menu_message_selection_dialogs_copy_text)) {
                    copySelected(selectedMessages, pickerDialog)
                },
                MenuOption(3, UiText.resource(R.string.menu_message_selection_dialogs_share_selected)) {
                    shareMessages(selectedMessages) { pickerDialog.dismiss() }
                },
                MenuOption(4, UiText.resource(R.string.menu_message_selection_dialogs_save_to_saved_messages)) {
                    saveSelectedToSavedMessages(chat, selectedMessages, pickerDialog)
                },
                MenuOption(5, UiText.resource(R.string.menu_message_selection_dialogs_delete_selected), isDestructive = true) {
                    showDeleteSelectedMenu(chat, selectedMessages, pickerDialog)
                },
            )
        menu("Actions (${selectedMessages.size} selected)", options)
    }

    private fun forwardSelected(
        chat: ChatModel,
        selectedMessages: List<MessageModel>,
        pickerDialog: OptionsMenuDialog,
    ) {
        val forwardable = MessageSelectPolicy.filterForwardable(selectedMessages)
        if (forwardable.isEmpty()) {
            notify("Selected messages cannot be forwarded", true)
            return
        }
        pickerDialog.dismiss()
        forwardDialogsProvider().showBatchForwardDialog(chat.id, forwardable)
    }

    private fun copySelected(
        selectedMessages: List<MessageModel>,
        pickerDialog: OptionsMenuDialog,
    ) {
        val formatted = MessageSelectPolicy.formatBatchCopyText(selectedMessages)
        if (formatted.isBlank()) {
            notify("No text to copy in selected messages", true)
            return
        }
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Messages", formatted))
        pickerDialog.dismiss()
        val label = if (selectedMessages.size == 1) "Copied to clipboard" else "Copied ${selectedMessages.size} messages to clipboard"
        notify(label, false)
    }

    private fun saveSelectedToSavedMessages(
        chat: ChatModel,
        selectedMessages: List<MessageModel>,
        pickerDialog: OptionsMenuDialog,
    ) {
        val forwardable = MessageSelectPolicy.filterForwardable(selectedMessages)
        if (forwardable.isEmpty()) {
            notify("Selected messages cannot be forwarded", true)
            return
        }
        val sortedIds = forwardable.map { it.id }.sorted().toLongArray()
        pickerDialog.dismiss()
        manager.openSavedMessages { savedChat, error ->
            if (savedChat == null) {
                runOnActiveUi {
                    notify(UserErrorFormatter.formatCallbackError(error, "Could not open Saved Messages"), true)
                }
            } else {
                apiProvider().forward(chat.id, savedChat.id, sortedIds) { result ->
                    runOnActiveUi {
                        result.fold(
                            onSuccess = { accepted ->
                                val count = accepted.messages.filterNotNull().size.coerceAtLeast(sortedIds.size)
                                notify("Saved $count messages to Saved Messages", false)
                            },
                            onFailure = { err ->
                                notify(UserErrorFormatter.formatCallbackError(err, "Could not save messages"), true)
                            },
                        )
                    }
                }
            }
        }
    }

    private fun showDeleteSelectedMenu(
        chat: ChatModel,
        selectedMessages: List<MessageModel>,
        pickerDialog: OptionsMenuDialog,
    ) {
        val ids = selectedMessages.map { it.id }.toLongArray()
        menu(
            "Delete selected",
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_message_selection_dialogs_for_me)) {
                    confirm("Delete ${ids.size} messages?", "Only from your history") {
                        pickerDialog.dismiss()
                        manager.deleteSelectedMessages(chat.id, ids, false) { result ->
                            runOnActiveUi {
                                result.fold(
                                    onSuccess = { notify("Messages deleted", false) },
                                    onFailure = { err ->
                                        notify(UserErrorFormatter.formatCallbackError(err, "Could not delete messages"), true)
                                    },
                                )
                            }
                        }
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_message_selection_dialogs_for_everyone)) {
                    confirm("Delete ${ids.size} messages?", "For everyone in the chat, if permitted") {
                        pickerDialog.dismiss()
                        manager.deleteSelectedMessages(chat.id, ids, true) { result ->
                            runOnActiveUi {
                                result.fold(
                                    onSuccess = { notify("Messages deleted", false) },
                                    onFailure = { err ->
                                        notify(UserErrorFormatter.formatCallbackError(err, "Could not delete messages"), true)
                                    },
                                )
                            }
                        }
                    }
                },
            ),
        )
    }

    private fun runOnActiveUi(block: () -> Unit) {
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) {
                block()
            }
        }
    }

    private companion object {
        const val MAX_SELECTABLE_MESSAGES = 100
        const val PAGE_SIZE = 9
    }
}

internal fun createFallbackForwardSaveDialogs(
    activity: AppCompatActivity,
    manager: TelegramManager,
    notify: (String, Boolean) -> Unit,
    activeChatTitle: () -> String,
): ForwardSaveDialogs =
    ForwardSaveDialogs(
        activity = activity,
        telegramManager = manager,
        notify = notify,
        host =
            object : ForwardSaveHost {
                override fun showChatPickerDialog(config: ChatPickerConfig) {
                    ChatPickerDialog(activity, manager, config).show()
                }

                override fun withDownloadedMedia(
                    msg: MessageModel,
                    onReady: (MessageModel) -> Unit,
                ) = onReady(msg)

                override fun activeChatTitle(): String = activeChatTitle()
            },
    )
