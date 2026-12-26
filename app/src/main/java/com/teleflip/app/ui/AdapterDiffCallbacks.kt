package com.teleflip.app.ui

import androidx.recyclerview.widget.DiffUtil
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.MessageModel

/**
 * Diff callbacks for the chat-list and message adapters, kept in their
 * own file so they can be unit-tested without loading the adapters
 * (which pull in RecyclerView, Coil and TelegramManager).
 */
class ChatDiffCallback : DiffUtil.ItemCallback<ChatModel>() {
    override fun areItemsTheSame(
        oldItem: ChatModel,
        newItem: ChatModel,
    ): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsTheSame(
        oldItem: ChatModel,
        newItem: ChatModel,
    ): Boolean {
        return oldItem == newItem
    }

    override fun getChangePayload(
        oldItem: ChatModel,
        newItem: ChatModel,
    ): Any? {
        val normalizedOld =
            oldItem.copy(
                lastMessage = newItem.lastMessage,
                draftText = newItem.draftText,
                activeChatAction = newItem.activeChatAction,
                time = newItem.time,
                unreadCount = newItem.unreadCount,
                isMarkedUnread = newItem.isMarkedUnread,
                unreadMentionCount = newItem.unreadMentionCount,
                unreadReactionCount = newItem.unreadReactionCount,
                unreadPollVoteCount = newItem.unreadPollVoteCount,
                order = newItem.order,
                lastMessageDate = newItem.lastMessageDate,
                lastMessageId = newItem.lastMessageId,
                lastReadInboxMessageId = newItem.lastReadInboxMessageId,
                secondaryMetadata = normalizeSecondaryForDiff(oldItem, newItem),
            )
        if (normalizedOld != newItem) return null

        var flags = 0
        if (
            oldItem.lastMessage != newItem.lastMessage ||
            oldItem.draftText != newItem.draftText ||
            oldItem.activeChatAction != newItem.activeChatAction
        ) {
            flags = flags or PAYLOAD_PREVIEW
        }
        val unreadCountsChanged =
            oldItem.unreadMentionCount != newItem.unreadMentionCount ||
                oldItem.unreadReactionCount != newItem.unreadReactionCount ||
                oldItem.unreadPollVoteCount != newItem.unreadPollVoteCount
        if (oldItem.time != newItem.time || unreadCountsChanged || senderChanged(oldItem, newItem)) {
            flags = flags or PAYLOAD_TIME
        }
        if (
            oldItem.unreadCount != newItem.unreadCount ||
            oldItem.isMarkedUnread != newItem.isMarkedUnread ||
            unreadCountsChanged
        ) {
            flags = flags or PAYLOAD_UNREAD
        }
        return if (flags != 0) flags else PAYLOAD_NO_VISUAL_CHANGE
    }

    private fun senderChanged(
        oldItem: ChatModel,
        newItem: ChatModel,
    ): Boolean =
        oldItem.hasMessageSenderChoice != newItem.hasMessageSenderChoice ||
            oldItem.messageSenderInfo != newItem.messageSenderInfo

    private fun normalizeSecondaryForDiff(
        oldItem: ChatModel,
        newItem: ChatModel,
    ): ChatSecondaryMetadata? {
        if (!senderChanged(oldItem, newItem)) return oldItem.secondaryMetadata
        return (oldItem.secondaryMetadata ?: ChatSecondaryMetadata.EMPTY)
            .copy(
                hasMessageSenderChoice = newItem.hasMessageSenderChoice,
                messageSenderInfo = newItem.messageSenderInfo,
            ).orNullIfEmpty()
    }

    companion object {
        const val PAYLOAD_PREVIEW = 1 shl 0
        const val PAYLOAD_TIME = 1 shl 1
        const val PAYLOAD_UNREAD = 1 shl 2
        const val PAYLOAD_NO_VISUAL_CHANGE = 1 shl 3
        const val PAYLOAD_ALL =
            PAYLOAD_PREVIEW or PAYLOAD_TIME or PAYLOAD_UNREAD or PAYLOAD_NO_VISUAL_CHANGE
    }
}

class MessageDiffCallback : DiffUtil.ItemCallback<MessageModel>() {
    override fun areItemsTheSame(
        oldItem: MessageModel,
        newItem: MessageModel,
    ): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsTheSame(
        oldItem: MessageModel,
        newItem: MessageModel,
    ): Boolean {
        return oldItem == newItem
    }
}
