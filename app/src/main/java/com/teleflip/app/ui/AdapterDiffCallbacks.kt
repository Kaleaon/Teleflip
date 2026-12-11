package com.teleflip.app.ui

import androidx.recyclerview.widget.DiffUtil
import com.teleflip.app.model.ChatModel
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
