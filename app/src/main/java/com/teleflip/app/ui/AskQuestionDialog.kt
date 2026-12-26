package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/**
 * Settings "Ask a Question" dialog: confirms, then opens a direct
 * chat with Telegram Support.
 *
 * CODE-01 slice 42 (standards gap list §5): extracted verbatim from
 * `MainActivity`. Input-engine commit, toasts and conversation
 * opening arrive as seams; behaviour is unchanged.
 */
class AskQuestionDialog(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val openConversation: (ChatModel) -> Unit,
) {
    fun showAskQuestionDialog() {
        commitInputEngines()
        if (telegramManager.authState.value !is AuthState.Ready) {
            notify("Please log in first to contact Telegram Support.", true)
            return
        }
        PromptDialog(
            activity,
            PromptSpec(
                title = "💬 Ask a Question",
                message =
                    "Telegram Support is staffed by volunteers. Please check the Telegram FAQ first for quick answers.\n\n" +
                        "Continue to open a direct chat with Telegram Support?",
                positive =
                    PromptAction("Continue") {
                        notify("Connecting to Telegram Support...", false)
                        telegramManager.openSupportChat { chat, err ->
                            activity.runOnUiThread {
                                if (chat != null) {
                                    openConversation(chat)
                                } else {
                                    notify(
                                        UserErrorFormatter.formatCallbackError(err, "Could not open Telegram Support"),
                                        true,
                                    )
                                }
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }
}
