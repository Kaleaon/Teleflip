package com.teleflip.app.model

/**
 * Scheduling policy for message, media, album, and poll sends.
 * TDLib rejects `MessageSchedulingStateSendWhenOnline` in groups,
 * channels, bots, and secret chats, so gate that row to non-secret
 * direct chats.
 */
object ScheduleSendPolicy {
    fun supportsSendWhenOnline(chat: ChatModel): Boolean = chat.chatType == ChatType.DIRECT && !chat.isSecretChat
}
