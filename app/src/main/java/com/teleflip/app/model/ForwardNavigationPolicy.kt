package com.teleflip.app.model

/**
 * Resolved navigation destination for a forwarded message's source or origin.
 */
sealed class ForwardJumpTarget {
    data class Message(
        val chatId: Long,
        val messageId: Long,
    ) : ForwardJumpTarget()

    data class Chat(
        val chatId: Long,
    ) : ForwardJumpTarget()

    data class DirectUser(
        val userId: Long,
    ) : ForwardJumpTarget()
}

/**
 * Priority-ordered jump target resolution for forwarded and Saved Messages items:
 * 1. Exact chat + message jump (`ForwardSource` or `MessageOriginChannel`)
 * 2. Source chat open (`MessageOriginChat` or chat-only source)
 * 3. Direct user chat open (`MessageOriginUser`)
 * 4. `null` for hidden-sender (`MessageOriginHiddenUser`) and non-forwarded messages.
 */
object ForwardNavigationPolicy {
    fun resolveTarget(message: MessageModel): ForwardJumpTarget? =
        resolveTarget(
            sourceChatId = message.forwardSourceChatId,
            sourceMessageId = message.forwardSourceMessageId,
            originUserId = message.forwardOriginUserId,
        )

    fun resolveTarget(
        sourceChatId: Long,
        sourceMessageId: Long,
        originUserId: Long,
    ): ForwardJumpTarget? =
        when {
            sourceChatId != 0L && sourceMessageId != 0L ->
                ForwardJumpTarget.Message(chatId = sourceChatId, messageId = sourceMessageId)
            sourceChatId != 0L ->
                ForwardJumpTarget.Chat(chatId = sourceChatId)
            originUserId != 0L ->
                ForwardJumpTarget.DirectUser(userId = originUserId)
            else -> null
        }

    fun isNavigable(message: MessageModel): Boolean = resolveTarget(message) != null
}
