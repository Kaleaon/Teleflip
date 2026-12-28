package com.teleflip.app.model

enum class MessageSenderKind {
    PERSONAL,
    CHANNEL,
    ANONYMOUS_ADMIN,
}

data class AvailableMessageSender(
    val userId: Long = 0L,
    val chatId: Long = 0L,
    val displayName: String,
    val needsPremium: Boolean = false,
    val kind: MessageSenderKind = MessageSenderKind.PERSONAL,
) {
    val isUser: Boolean get() = userId != 0L
    val isChat: Boolean get() = chatId != 0L
}

object SendAsPolicy {
    fun menuLabel(chat: ChatModel): String {
        val activeName = chat.messageSenderName.trim()
        return if (activeName.isNotEmpty()) "Send As: $activeName" else "Send As"
    }

    fun isActive(
        chat: ChatModel,
        sender: AvailableMessageSender,
    ): Boolean =
        when {
            sender.isUser && chat.messageSenderUserId != 0L -> sender.userId == chat.messageSenderUserId
            sender.isChat && chat.messageSenderChatId != 0L -> sender.chatId == chat.messageSenderChatId
            else -> false
        }

    fun activeIndex(
        chat: ChatModel,
        senders: List<AvailableMessageSender>,
    ): Int = senders.indexOfFirst { isActive(chat, it) }

    fun bannerText(
        chat: ChatModel,
        senders: List<AvailableMessageSender>,
    ): String {
        val activeSender = senders.firstOrNull { isActive(chat, it) }
        val resolvedName =
            activeSender?.displayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: chat.messageSenderName.trim()
        val kindTag =
            when {
                activeSender != null -> bannerKindTag(activeSender.kind)
                chat.messageSenderUserId != 0L -> "Personal"
                chat.messageSenderChatId != 0L && chat.messageSenderChatId == chat.id -> "Anonymous admin"
                chat.messageSenderChatId != 0L -> "Channel"
                else -> ""
            }
        return when {
            resolvedName.isEmpty() -> "Current: Default"
            kindTag.isEmpty() -> "Current: $resolvedName"
            else -> "Current: $resolvedName ($kindTag)"
        }
    }

    fun rowTitle(
        sender: AvailableMessageSender,
        isActive: Boolean,
    ): String {
        val prefix = if (isActive) "✓ " else ""
        val premiumSuffix = if (sender.needsPremium) " (Premium)" else ""
        return "$prefix${sender.displayName}$premiumSuffix"
    }

    fun rowSubtitle(
        sender: AvailableMessageSender,
        isActive: Boolean,
    ): String {
        val base =
            when (sender.kind) {
                MessageSenderKind.PERSONAL -> "Personal account"
                MessageSenderKind.CHANNEL -> "Public channel"
                MessageSenderKind.ANONYMOUS_ADMIN -> "Anonymous admin"
            }
        return when {
            isActive -> "$base · Active"
            sender.needsPremium -> "$base · Requires Telegram Premium"
            else -> base
        }
    }

    private fun bannerKindTag(kind: MessageSenderKind): String =
        when (kind) {
            MessageSenderKind.PERSONAL -> "Personal"
            MessageSenderKind.CHANNEL -> "Channel"
            MessageSenderKind.ANONYMOUS_ADMIN -> "Anonymous admin"
        }
}
