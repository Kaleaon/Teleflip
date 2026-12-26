// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel

internal class ChatPickerAdapter(
    private val isSavedMessages: (ChatModel) -> Boolean,
    private val isSelected: (Long) -> Boolean,
    private val onToggleChat: (ChatModel) -> Unit,
) : RecyclerView.Adapter<ChatPickerAdapter.ChatRowViewHolder>() {
    private val items = mutableListOf<ChatModel>()

    class ChatRowViewHolder(
        itemView: View,
    ) : RecyclerView.ViewHolder(itemView) {
        val checkbox: TextView = itemView.findViewById(R.id.tv_picker_checkbox)
        val title: TextView = itemView.findViewById(R.id.tv_picker_chat_title)
        val subtitle: TextView = itemView.findViewById(R.id.tv_picker_chat_subtitle)
    }

    fun submitList(newItems: List<ChatModel>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): ChatModel? = items.getOrNull(position)

    fun currentItems(): List<ChatModel> = items.toList()

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ChatRowViewHolder {
        val view =
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_chat_picker_row, parent, false)
        return ChatRowViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ChatRowViewHolder,
        position: Int,
    ) {
        val chat = items[position]
        val saved = isSavedMessages(chat)
        val selected = isSelected(chat.id)
        holder.title.text = chat.title
        holder.subtitle.text = ChatPickerPolicy.rowSubtitle(chat, saved)
        holder.checkbox.text = if (selected) "✓" else ""
        holder.checkbox.setBackgroundResource(
            if (selected) R.drawable.bg_picker_checkbox_checked else R.drawable.bg_picker_checkbox_unchecked,
        )
        holder.itemView.contentDescription = ChatPickerPolicy.rowContentDescription(chat, saved, selected)
        holder.itemView.setOnClickListener {
            onToggleChat(chat)
        }
    }
}
