package com.teleflip.app.ui

import android.text.format.DateFormat
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PinnedBannerPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/**
 * Keypad-first Pinned Messages list dialog built on [OptionsMenuDialog].
 * Displays pinned messages newest-first across 1-9 keypad pages with
 * snippet titles, sender + date subtitles, Left Softkey per-pin Actions,
 * and a permission-gated destructive Unpin All action confirmed via
 * [DestructiveActionDialog].
 */
class PinnedMessagesDialog(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val onJumpToMessage: (ChatModel, Long) -> Unit,
    private val onShowToast: (String, Boolean) -> Unit,
    private val onPinsChanged: (ChatModel) -> Unit,
) {
    fun show(
        chat: ChatModel,
        messagesList: List<MessageModel>,
    ) {
        val liveChat = resolveLiveChat(chat)
        val newestFirstIds = liveChat.getEffectivePinnedMessageIds().reversed()
        if (newestFirstIds.isEmpty()) return

        var listDialog: OptionsMenuDialog? = null
        val canUnpinAll = telegramManager.canUnpinAllMessages(liveChat)
        val options =
            buildOptions(
                chat = liveChat,
                newestFirstIds = newestFirstIds,
                messagesList = messagesList,
                canUnpinAll = canUnpinAll,
                onConfirmUnpinAll = { currentChat, count ->
                    showUnpinAllConfirmation(currentChat, count, listDialog)
                },
            )

        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Pinned Messages (${newestFirstIds.size})",
                options = options,
                centerSoftkeyLabel = "Jump",
                leftLabel = "Actions",
                onLeft = {
                    val focused = listDialog?.getFocusedOption() ?: return@OptionsMenuDialog
                    val freshChat = resolveLiveChat(liveChat)
                    val freshIds = freshChat.getEffectivePinnedMessageIds().reversed()
                    if (freshIds.isEmpty()) {
                        listDialog?.dismiss()
                        return@OptionsMenuDialog
                    }
                    showRowActionsMenu(
                        chat = freshChat,
                        newestFirstIds = freshIds,
                        focusedOption = focused,
                        parentDialog = listDialog,
                    )
                },
            ).apply {
                hintActionLabel = "Jump"
            }
        listDialog = dialog
        dialog.show()
    }

    private fun buildOptions(
        chat: ChatModel,
        newestFirstIds: List<Long>,
        messagesList: List<MessageModel>,
        canUnpinAll: Boolean,
        onConfirmUnpinAll: (ChatModel, Int) -> Unit,
    ): List<MenuOption> {
        val loadedById = messagesList.associateBy { it.id }
        val is24Hour = DateFormat.is24HourFormat(activity)
        val rows =
            newestFirstIds.mapIndexed { index, msgId ->
                val loaded = loadedById[msgId]
                val cached = telegramManager.getPinnedMessagePreview(chat.id, msgId)
                val snippet = PinnedBannerPolicy.resolveSnippet(loaded, cached)
                val sender =
                    loaded?.senderName?.takeIf { it.isNotBlank() }
                        ?: cached?.senderName.orEmpty()
                val timestamp =
                    loaded?.dateSeconds?.takeIf { it > 0 }
                        ?: cached?.timestampSeconds
                        ?: 0
                val subtitle =
                    PinnedBannerPolicy.formatPinSubtitle(
                        senderName = sender,
                        timestampSeconds = timestamp,
                        timeFallback = loaded?.time.orEmpty(),
                        is24Hour = is24Hour,
                    )
                MenuOption(
                    id = index,
                    title = snippet,
                    subtitle = subtitle,
                    centerSoftkeyLabel = "Jump",
                    action = { onJumpToMessage(chat, msgId) },
                )
            }
        return if (canUnpinAll) {
            rows +
                MenuOption(
                    id = UNPIN_ALL_OPTION_ID,
                    title = UiText.resource(R.string.menu_pinned_messages_unpin_all, newestFirstIds.size),
                    isDestructive = true,
                    centerSoftkeyLabel = "Select",
                    action = { onConfirmUnpinAll(chat, newestFirstIds.size) },
                )
        } else {
            rows
        }
    }

    private fun showRowActionsMenu(
        chat: ChatModel,
        newestFirstIds: List<Long>,
        focusedOption: MenuOption,
        parentDialog: OptionsMenuDialog?,
    ) {
        val canUnpinAll = telegramManager.canUnpinAllMessages(chat)
        val actions = mutableListOf<MenuOption>()
        if (focusedOption.id != UNPIN_ALL_OPTION_ID && focusedOption.id in newestFirstIds.indices) {
            val targetId = newestFirstIds[focusedOption.id]
            actions.add(
                MenuOption(
                    id = ACTION_UNPIN_SINGLE,
                    title = UiText.resource(R.string.menu_pinned_messages_unpin_message),
                    isDestructive = true,
                    action = { unpinSingleMessage(chat, targetId, parentDialog) },
                ),
            )
        }
        if (canUnpinAll) {
            actions.add(
                MenuOption(
                    id = ACTION_UNPIN_ALL,
                    title = UiText.resource(R.string.menu_pinned_messages_unpin_all, newestFirstIds.size),
                    isDestructive = true,
                    action = { showUnpinAllConfirmation(chat, newestFirstIds.size, parentDialog) },
                ),
            )
        }
        if (actions.isEmpty()) return
        OptionsMenuDialog(
            context = activity,
            title = "Pinned Message Actions",
            options = actions,
            centerSoftkeyLabel = "Select",
        ).show()
    }

    private fun unpinSingleMessage(
        chat: ChatModel,
        messageId: Long,
        parentDialog: OptionsMenuDialog?,
    ) {
        telegramManager.togglePinMessage(chat.id, messageId, currentPinned = true) { isNowPinned ->
            val updatedChat = resolveLiveChat(chat)
            onPinsChanged(updatedChat)
            if (isNowPinned) {
                onShowToast("Failed to unpin message", true)
            } else {
                onShowToast("Message unpinned", false)
                refreshOrDismissParent(updatedChat, parentDialog)
            }
        }
    }

    private fun refreshOrDismissParent(
        chat: ChatModel,
        parentDialog: OptionsMenuDialog?,
    ) {
        val dialog = parentDialog ?: return
        if (!dialog.isShowing) return
        val remainingIds = chat.getEffectivePinnedMessageIds().reversed()
        if (remainingIds.isEmpty()) {
            dialog.dismiss()
            return
        }
        val liveMessages = telegramManager.messages.value[chat.id].orEmpty()
        val updatedOptions =
            buildOptions(
                chat = chat,
                newestFirstIds = remainingIds,
                messagesList = liveMessages,
                canUnpinAll = telegramManager.canUnpinAllMessages(chat),
                onConfirmUnpinAll = { currentChat, count ->
                    showUnpinAllConfirmation(currentChat, count, dialog)
                },
            )
        dialog.updateOptions(
            newOptions = updatedOptions,
            newTitle = "Pinned Messages (${remainingIds.size})",
            preserveFocus = true,
        )
    }

    private fun showUnpinAllConfirmation(
        chat: ChatModel,
        pinCount: Int,
        parentDialog: OptionsMenuDialog?,
    ) {
        DestructiveActionDialog(
            context = activity,
            spec = buildUnpinAllSpec(chat.title, pinCount),
            onConfirm = {
                parentDialog?.dismiss()
                onPinsChanged(chat.copy(pinnedMessageId = 0L, pinnedMessageIds = emptyList()))
                telegramManager.unpinAllMessages(chat.id) { success, error ->
                    val updatedChat = resolveLiveChat(chat)
                    onPinsChanged(updatedChat)
                    if (success) {
                        onShowToast("Unpinned all messages", false)
                    } else {
                        val message = error?.takeIf { it.isNotBlank() } ?: "Failed to unpin all messages"
                        onShowToast(message, true)
                    }
                }
            },
        ).show()
    }

    private fun resolveLiveChat(chat: ChatModel): ChatModel =
        telegramManager.getChatSnapshot(chat.id)
            ?: telegramManager.chats.value.find { it.id == chat.id }
            ?: chat

    companion object {
        private const val UNPIN_ALL_OPTION_ID = -1
        private const val ACTION_UNPIN_SINGLE = 1
        private const val ACTION_UNPIN_ALL = 2

        fun buildUnpinAllSpec(
            chatTitle: String,
            pinCount: Int,
        ): DeletionPromptSpec {
            val cleanTitle = chatTitle.trim().ifBlank { "this chat" }
            val noun = if (pinCount == 1) "pinned message" else "pinned messages"
            return DeletionPromptSpec(
                title = "Unpin All Messages?",
                message = "Unpin all $pinCount $noun in \"$cleanTitle\"?",
                confirmLabel = "Unpin All",
                cancelLabel = "Cancel",
                scopes =
                    listOf(
                        DeletionScopeOption(
                            label = "Unpin all ($pinCount)",
                            description = "Removes all $pinCount $noun from \"$cleanTitle\".",
                            revoke = false,
                        ),
                    ),
            )
        }
    }
}
