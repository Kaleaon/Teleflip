package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat's send-as sender.
 * `TdApi.Chat.messageSenderId` (the sender
 * selected to send messages in the chat, null
 * when the user can't change it) and
 * `UpdateChatMessageSender` were both dropped,
 * so nothing in the list warned that outgoing
 * messages in this chat go out under a chosen
 * send-as identity — for example posting as the
 * channel or anonymously as an admin — before a
 * keypad user opened it and sent. Display only;
 * the sender itself is not changed here.
 */
object MessageSenderLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        hasMessageSenderChoice: Boolean,
        senderName: String = "",
    ): UiText? {
        if (!hasMessageSenderChoice) return null
        val trimmed = senderName.trim()
        return if (trimmed.isNotEmpty()) {
            UiText.resource(R.string.label_message_sender_send_as_named, trimmed)
        } else {
            BooleanMetadataLabel.MESSAGE_SENDER.metaSuffix(true)
        }
    }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(
        hasMessageSenderChoice: Boolean,
        senderName: String = "",
    ): UiText? {
        if (!hasMessageSenderChoice) return null
        val trimmed = senderName.trim()
        return if (trimmed.isNotEmpty()) {
            UiText.resource(R.string.label_message_sender_sending_as_named, trimmed)
        } else {
            BooleanMetadataLabel.MESSAGE_SENDER.contentDescription(true)
        }
    }
}
