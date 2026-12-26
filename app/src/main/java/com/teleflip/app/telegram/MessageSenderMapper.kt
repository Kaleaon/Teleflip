package com.teleflip.app.telegram

import com.teleflip.app.model.AvailableMessageSender
import com.teleflip.app.model.ChatMessageSenderInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageSenderKind
import org.drinkless.tdlib.TdApi

internal data class MessageSenderIdentity(
    val hasChoice: Boolean = false,
    val userId: Long = 0L,
    val chatId: Long = 0L,
    val displayName: String = "",
) {
    fun toInfoOrNull(): ChatMessageSenderInfo? =
        if (!hasChoice) {
            null
        } else {
            ChatMessageSenderInfo(
                userId = userId,
                chatId = chatId,
                displayName = displayName,
            )
        }
}

internal fun extractMessageSenderIdentity(
    sender: TdApi.MessageSender?,
    existingModel: ChatModel?,
    targetChatId: Long,
    fallbackChatTitle: String = "",
    resolveCachedSenderName: (TdApi.MessageSender?) -> String = { "" },
): MessageSenderIdentity {
    if (sender == null) {
        return MessageSenderIdentity()
    }
    val userId = (sender as? TdApi.MessageSenderUser)?.userId ?: 0L
    val senderChatId = (sender as? TdApi.MessageSenderChat)?.chatId ?: 0L
    val cachedName = resolveCachedSenderName(sender).trim()
    val resolvedName =
        when {
            cachedName.isNotEmpty() -> cachedName
            senderChatId != 0L && senderChatId == targetChatId && fallbackChatTitle.isNotBlank() -> fallbackChatTitle.trim()
            existingModel != null &&
                existingModel.messageSenderUserId == userId &&
                existingModel.messageSenderChatId == senderChatId -> existingModel.messageSenderName.trim()
            else -> ""
        }
    return MessageSenderIdentity(
        hasChoice = true,
        userId = userId,
        chatId = senderChatId,
        displayName = resolvedName,
    )
}

internal fun formatTdUserDisplayName(user: TdApi.User): String {
    val fullName = "${user.firstName.orEmpty()} ${user.lastName.orEmpty()}".trim()
    if (fullName.isNotEmpty()) return fullName
    val username = user.usernames?.activeUsernames?.firstOrNull()?.trim().orEmpty()
    return if (username.isNotEmpty()) "@$username" else "User ${user.id}"
}

internal fun toAvailableMessageSender(
    targetChatId: Long,
    tdSender: TdApi.ChatMessageSender,
    resolvedName: String,
): AvailableMessageSender? {
    return when (val sender = tdSender.sender) {
        is TdApi.MessageSenderUser ->
            AvailableMessageSender(
                userId = sender.userId,
                displayName = resolvedName.trim().ifEmpty { "User ${sender.userId}" },
                needsPremium = tdSender.needsPremium,
                kind = MessageSenderKind.PERSONAL,
            )
        is TdApi.MessageSenderChat ->
            AvailableMessageSender(
                chatId = sender.chatId,
                displayName = resolvedName.trim().ifEmpty { "Channel ${sender.chatId}" },
                needsPremium = tdSender.needsPremium,
                kind =
                    if (sender.chatId == targetChatId) {
                        MessageSenderKind.ANONYMOUS_ADMIN
                    } else {
                        MessageSenderKind.CHANNEL
                    },
            )
        else -> null
    }
}
