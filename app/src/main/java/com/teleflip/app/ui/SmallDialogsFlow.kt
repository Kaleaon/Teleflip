package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the small-dialogs flow reads. */
class SmallDialogsState(
    val telegramManager: () -> TelegramManager,
)

/** MainActivity actions the small-dialogs flow calls back into. */
class SmallDialogsActions(
    val commitActiveInputEngines: () -> Unit,
    val confirmPaidSend: (ChatModel, (Long) -> Unit) -> Unit = { _, onConfirm -> onConfirm(0L) },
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
        val quicks =
            listOf(
                "OK! 👍",
                "On my way! 🚗",
                "Call you in a few minutes.",
                "Sounds good!",
                "Can't talk right now, will reply later.",
                "Sent from my Android Flip Phone 📱",
            )
        val options =
            quicks.mapIndexed { index, text ->
                MenuOption(index + 1, text) {
                    actions.confirmPaidSend(chat) { paidStarCount ->
                        state.telegramManager().sendMessage(chat.id, text, paidMessageStarCount = paidStarCount)
                    }
                }
            }
        OptionsMenuDialog(activity, "Quick Replies", options).show()
    }

    fun showSymbolsDialog(onSelected: (String) -> Unit) {
        actions.commitActiveInputEngines()
        SymbolsDialog(activity, onSelected).show()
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
}
