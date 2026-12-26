package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/** Host seams back into `MainActivity` for [AccessibilityActions]. */
@Suppress("ComplexInterface")
interface AccessibilityActionsHost {
    fun openConversation(chat: ChatModel)

    fun archiveOrUnarchiveChat(chat: ChatModel)

    fun startReply(msg: MessageModel)

    fun jumpToQuotedMessage(quotedMessageId: Long): Boolean

    fun showReactionPicker(msg: MessageModel)

    fun deleteMessageWithUndo(msg: MessageModel)

    fun transcribeVoice(msg: MessageModel)

    fun playVoice(msg: MessageModel)

    fun openLinks(msg: MessageModel)

    fun activeChatListTarget(): ChatListTarget
}

/**
 * Custom accessibility actions for chat rows and message rows
 * (open/pin/mute/archive; reply/jump/react/copy/delete/
 * transcribe/play-voice/open-link/pin). Extracted verbatim from
 * `MainActivity` (CODE-01 slice 30); navigation, reply, reaction,
 * transcription, playback, and link handling stay in
 * `MainActivity` behind [AccessibilityActionsHost].
 */
class AccessibilityActions(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val host: AccessibilityActionsHost,
) {
    fun handleChatAccessibilityAction(
        actionId: Int,
        chat: ChatModel,
    ): Boolean {
        return when (actionId) {
            R.id.action_chat_open -> {
                host.openConversation(chat)
                true
            }
            R.id.action_chat_pin, R.id.action_chat_unpin -> {
                telegramManager.toggleChatPin(chat.id, chat.isPinned, host.activeChatListTarget()) { isPinned ->
                    notify(if (isPinned) "Chat pinned" else "Chat unpinned", false)
                }
                true
            }
            R.id.action_chat_mute, R.id.action_chat_unmute -> {
                telegramManager.toggleChatMute(chat.id, chat.isMuted) { isMuted ->
                    notify(if (isMuted) "Chat muted" else "Chat unmuted", false)
                }
                true
            }
            R.id.action_chat_archive, R.id.action_chat_unarchive -> {
                host.archiveOrUnarchiveChat(chat)
                true
            }
            else -> false
        }
    }

    fun handleMessageAccessibilityAction(
        actionId: Int,
        msg: MessageModel,
    ): Boolean {
        return when (actionId) {
            R.id.action_message_reply -> {
                host.startReply(msg)
                true
            }
            R.id.action_message_jump_to_quoted -> {
                if (msg.replyToMessageId != 0L) {
                    host.jumpToQuotedMessage(msg.replyToMessageId)
                    true
                } else {
                    false
                }
            }
            R.id.action_message_react -> {
                host.showReactionPicker(msg)
                true
            }
            R.id.action_message_copy -> {
                if (msg.text.isNotBlank()) {
                    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Message", msg.text))
                    notify("Copied to clipboard", false)
                    true
                } else {
                    false
                }
            }
            R.id.action_message_delete -> {
                host.deleteMessageWithUndo(msg)
                true
            }
            R.id.action_message_transcribe -> {
                host.transcribeVoice(msg)
                true
            }
            R.id.action_message_play_voice -> {
                host.playVoice(msg)
                true
            }
            R.id.action_message_open_link -> {
                host.openLinks(msg)
                true
            }
            R.id.action_message_pin, R.id.action_message_unpin -> {
                telegramManager.togglePinMessage(msg.chatId, msg.id, msg.isPinned) { isNowPinned ->
                    notify(if (isNowPinned) "Message pinned" else "Message unpinned", false)
                }
                true
            }
            else -> false
        }
    }
}
