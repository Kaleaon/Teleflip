package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForwardJumpTarget
import com.teleflip.app.model.ForwardNavigationPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Shared navigation funnel for jumping from a forwarded message's header chip
 * or Options menu row to its original message, source chat, or sender DM.
 */
internal fun navigateToForwardSource(
    msg: MessageModel,
    telegramManager: TelegramManager,
    openConversation: (ChatModel, Long?) -> Unit,
    notify: (String, Boolean) -> Unit,
) {
    when (val target = ForwardNavigationPolicy.resolveTarget(msg)) {
        is ForwardJumpTarget.Message -> {
            telegramManager.resolveChatById(target.chatId) { chat, error ->
                if (chat != null) {
                    openConversation(chat, target.messageId)
                } else {
                    notify(error ?: "Original chat is inaccessible", true)
                }
            }
        }
        is ForwardJumpTarget.Chat -> {
            telegramManager.resolveChatById(target.chatId) { chat, error ->
                if (chat != null) {
                    openConversation(chat, null)
                } else {
                    notify(error ?: "Original chat is inaccessible", true)
                }
            }
        }
        is ForwardJumpTarget.DirectUser -> {
            telegramManager.openDirectChat(target.userId) { directChat, error ->
                if (directChat != null) {
                    openConversation(directChat, null)
                } else {
                    val label = msg.forwardedFrom.ifBlank { "this user" }
                    notify(error ?: "Could not open a chat with $label", true)
                }
            }
        }
        null -> Unit
    }
}
