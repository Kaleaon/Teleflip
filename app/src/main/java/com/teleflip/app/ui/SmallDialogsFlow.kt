package com.teleflip.app.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.QuickActionPolicy
import com.teleflip.app.model.QuickReplyPolicy
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.QuickActionRepository
import com.teleflip.app.storage.QuickReplyRepository
import com.teleflip.app.telegram.TelegramManager
import java.util.Locale

/** Live MainActivity state the small-dialogs flow reads. */
class SmallDialogsState(
    val telegramManager: () -> TelegramManager,
    val activeReplyMessage: () -> MessageModel? = { null },
    val activeReplyQuote: () -> QuoteChunk? = { null },
    val layoutSlowModeBanner: () -> View? = { null },
)

/** MainActivity actions the small-dialogs flow calls back into. */
class SmallDialogsActions(
    val commitActiveInputEngines: () -> Unit,
    val confirmPaidSend: (ChatModel, (Long) -> Unit) -> Unit = { _, onConfirm -> onConfirm(0L) },
    val clearReplyOrEditMode: () -> Unit = {},
    val notify: (String, Boolean) -> Unit = { _, _ -> },
    val showQuickAction: (ChatModel, String) -> Unit = { _, _ -> },
)

/**
 * Quick-replies menu, symbols picker, and the account-reset
 * confirmation dialog. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 58); the stubs there delegate here, and live
 * state plus actions arrive as providers so constructing this
 * holder forces nothing early.
 */
class SmallDialogsFlow(
    private val activity: AppCompatActivity,
    private val state: SmallDialogsState,
    private val actions: SmallDialogsActions,
) {
    fun showQuickRepliesMenu(chat: ChatModel) {
        actions.commitActiveInputEngines()
        val quicks = QuickReplyRepository.load(activity)
        val replying = state.activeReplyMessage()
        val quote = state.activeReplyQuote()
        val replyBanner = replying?.let { QuickReplyPolicy.formatReplyBanner(it, quote) }
        // Customizable pinned actions (sticker/photo/...) sit above
        // the phrases; Manage Quick Replies toggles which show.
        val options = mutableListOf<MenuOption>()
        QuickActionRepository.load(activity).forEach { action ->
            options.add(
                MenuOption(options.size + 1, UiText.resource(quickActionLabelRes(action))) {
                    actions.showQuickAction(chat, action)
                },
            )
        }
        if (quicks.isEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_add_quick_reply)) {
                    showAddQuickReplyDialog(chat)
                },
            )
        } else {
            quicks.forEach { text ->
                options.add(
                    MenuOption(options.size + 1, text) {
                        sendQuickReply(chat, text)
                    },
                )
            }
        }
        var dialogRef: OptionsMenuDialog? = null
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Quick Replies",
                options = options,
                centerSoftkeyLabel = if (quicks.isEmpty() && options.size <= 1) "Add" else "Send",
                leftLabel = "Manage",
                onLeft = {
                    dialogRef?.dismiss()
                    showManageQuickRepliesMenu(chat)
                },
            ).apply {
                subtitleBanner = replyBanner
                hintActionLabel = if (quicks.isEmpty() && options.size <= 1) "Add" else "Send"
                secondaryHint = "Empty compose Center key opens Quick Replies"
            }
        dialogRef = dialog
        dialog.show()
    }

    private fun sendQuickReply(
        chat: ChatModel,
        text: String,
    ) {
        val remainingSlowModeSec = state.telegramManager().getSlowModeRemainingSeconds(chat.id)
        if (remainingSlowModeSec > 0) {
            val minutes = remainingSlowModeSec / SECONDS_PER_MINUTE
            val secs = remainingSlowModeSec % SECONDS_PER_MINUTE
            val formatted = String.format(Locale.US, "%02d:%02d", minutes, secs)
            val warningText = "Slow mode is active. Wait $formatted to send next message."
            actions.notify(warningText, true)
            AccessibilityAnnouncer.announce(state.layoutSlowModeBanner(), warningText)
            return
        }
        val replying = state.activeReplyMessage()
        val quote = state.activeReplyQuote()
        actions.confirmPaidSend(chat) { paidStarCount ->
            state.telegramManager().cancelTypingAction(chat.id, chat.activeTopicId)
            if (replying != null) {
                actions.clearReplyOrEditMode()
            }
            state.telegramManager().sendMessage(
                chatId = chat.id,
                text = text,
                replyToMessageId = replying?.id ?: 0L,
                quoteText = if (replying != null) quote?.text else null,
                quotePosition = if (replying != null) quote?.position ?: 0 else 0,
                paidMessageStarCount = paidStarCount,
            )
        }
    }

    private fun showManageQuickRepliesMenu(chat: ChatModel) {
        val quicks = QuickReplyRepository.load(activity)
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_add_quick_reply)) {
                if (quicks.size >= QuickReplyPolicy.MAX_QUICK_REPLIES) {
                    actions.notify("Maximum of ${QuickReplyPolicy.MAX_QUICK_REPLIES} quick replies reached", true)
                    showManageQuickRepliesMenu(chat)
                } else {
                    showAddQuickReplyDialog(chat)
                }
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_quick_actions)) {
                showQuickActionsMenu(chat)
            },
        )
        quicks.forEachIndexed { index, phrase ->
            options.add(
                MenuOption(options.size + 1, phrase) {
                    showQuickReplyItemActions(chat, index, phrase, quicks.size)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_reset_to_defaults), isDestructive = true) {
                showResetQuickRepliesConfirmation(chat)
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = "Manage Quick Replies",
            options = options,
            onCancel = { showQuickRepliesMenu(chat) },
        ).show()
    }

    private fun quickActionLabelRes(action: String): Int =
        when (action) {
            QuickActionPolicy.ACTION_PHOTO -> R.string.menu_attach_menu_dialogs_send_photo
            QuickActionPolicy.ACTION_VIDEO -> R.string.menu_attach_menu_dialogs_send_video
            QuickActionPolicy.ACTION_FILE -> R.string.menu_attach_menu_dialogs_send_file_document_plain
            QuickActionPolicy.ACTION_VOICE -> R.string.menu_attach_menu_dialogs_record_voice_message
            else -> R.string.menu_attach_menu_dialogs_send_sticker_gif
        }

    /**
     * D-pad friendly customization for the pinned Quick-menu actions:
     * each row toggles one action on/off and re-renders in place.
     */
    private fun showQuickActionsMenu(chat: ChatModel) {
        var dialogRef: OptionsMenuDialog? = null
        val enabled = QuickActionRepository.load(activity)
        val options =
            QuickActionPolicy.ALL_ACTIONS.mapIndexed { index, action ->
                val stateLabel =
                    if (action in enabled) {
                        R.string.menu_small_dialogs_flow_quick_action_on
                    } else {
                        R.string.menu_small_dialogs_flow_quick_action_off
                    }
                MenuOption(
                    index + 1,
                    UiText.resource(
                        R.string.menu_small_dialogs_flow_quick_action_toggle,
                        UiText.resource(quickActionLabelRes(action)),
                        UiText.resource(stateLabel),
                    ),
                ) {
                    QuickActionRepository.toggle(activity, action)
                    dialogRef?.dismiss()
                    showQuickActionsMenu(chat)
                }
            }
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Quick Actions",
                options = options,
                onCancel = { showManageQuickRepliesMenu(chat) },
            )
        dialogRef = dialog
        dialog.show()
    }

    private fun showAddQuickReplyDialog(chat: ChatModel) {
        KeypadTextDialog(
            context = activity,
            title = "Add Quick Reply",
            timeoutMs = state.telegramManager().keypadTimeoutMs,
            submitLabel = "Save",
            hint = "Enter quick reply phrase",
            onCancel = { showManageQuickRepliesMenu(chat) },
        ) { raw ->
            val updated = QuickReplyRepository.add(activity, raw)
            if (updated == null) {
                val message =
                    if (QuickReplyPolicy.normalizePhrase(raw) == null) {
                        "Quick reply cannot be empty"
                    } else {
                        "Maximum of ${QuickReplyPolicy.MAX_QUICK_REPLIES} quick replies reached"
                    }
                actions.notify(message, true)
                showManageQuickRepliesMenu(chat)
            } else {
                actions.notify("Quick reply added", false)
                showQuickRepliesMenu(chat)
            }
        }.show()
    }

    private fun showQuickReplyItemActions(
        chat: ChatModel,
        index: Int,
        phrase: String,
        totalCount: Int,
    ) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_edit_phrase)) {
                showEditQuickReplyDialog(chat, index, phrase)
            },
        )
        if (index > 0) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_move_up)) {
                    QuickReplyRepository.moveUp(activity, index)
                    showManageQuickRepliesMenu(chat)
                },
            )
        }
        if (index < totalCount - 1) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_move_down)) {
                    QuickReplyRepository.moveDown(activity, index)
                    showManageQuickRepliesMenu(chat)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_small_dialogs_flow_delete), isDestructive = true) {
                showDeleteQuickReplyConfirmation(chat, index, phrase)
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = phrase.take(ITEM_TITLE_MAX_CHARS),
            options = options,
            onCancel = { showManageQuickRepliesMenu(chat) },
        ).show()
    }

    private fun showEditQuickReplyDialog(
        chat: ChatModel,
        index: Int,
        currentPhrase: String,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Edit Quick Reply",
            initial = currentPhrase,
            timeoutMs = state.telegramManager().keypadTimeoutMs,
            submitLabel = "Save",
            hint = "Enter quick reply phrase",
            onCancel = { showManageQuickRepliesMenu(chat) },
        ) { raw ->
            val updated = QuickReplyRepository.edit(activity, index, raw)
            if (updated == null) {
                actions.notify("Quick reply cannot be empty", true)
                showManageQuickRepliesMenu(chat)
            } else {
                actions.notify("Quick reply updated", false)
                showQuickRepliesMenu(chat)
            }
        }.show()
    }

    private fun showDeleteQuickReplyConfirmation(
        chat: ChatModel,
        index: Int,
        phrase: String,
    ) {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Delete Quick Reply?",
                message = "Delete \"$phrase\"?",
                positive =
                    PromptAction("Delete") {
                        QuickReplyRepository.delete(activity, index)
                        actions.notify("Quick reply deleted", false)
                        showManageQuickRepliesMenu(chat)
                    },
                negative = PromptAction("Cancel") { showManageQuickRepliesMenu(chat) },
                destructive = true,
                onCancel = { showManageQuickRepliesMenu(chat) },
            ),
        ).show()
    }

    private fun showResetQuickRepliesConfirmation(chat: ChatModel) {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Reset Quick Replies?",
                message = "Replace your quick replies with the ${QuickReplyPolicy.DEFAULT_QUICK_REPLIES.size} default phrases?",
                positive =
                    PromptAction("Reset") {
                        QuickReplyRepository.resetToDefaults(activity)
                        actions.notify("Quick replies reset to defaults", false)
                        showQuickRepliesMenu(chat)
                    },
                negative = PromptAction("Cancel") { showManageQuickRepliesMenu(chat) },
                destructive = true,
                onCancel = { showManageQuickRepliesMenu(chat) },
            ),
        ).show()
    }

    fun showSymbolsDialog(
        onOpenEmojiPicker: (() -> Unit)? = null,
        onSelected: (String) -> Unit,
    ) {
        actions.commitActiveInputEngines()
        SymbolsDialog(activity, onOpenEmojiPicker = onOpenEmojiPicker, onSymbolSelected = onSelected).show()
    }

    fun showAccountResetConfirmationDialog() {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Reset Account?",
                message =
                    "Warning: Resetting your account will permanently delete your session and cloud messages for this account. " +
                        "This action cannot be undone. Are you sure you want to reset your account?",
                positive = PromptAction("Reset Account") { state.telegramManager().resetAccount() },
                negative = PromptAction("Cancel"),
                destructive = true,
            ),
        ).show()
    }

    companion object {
        private const val SECONDS_PER_MINUTE = 60
        private const val ITEM_TITLE_MAX_CHARS = 28
    }
}
