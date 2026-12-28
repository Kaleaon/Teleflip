// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.formatTimeOfDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Read-only chat preview modal extending [BaseDialog].
 *
 * Fetches a bounded batch of recent messages via [TelegramManager.getChatHistoryBatch]
 * without calling `TdApi.OpenChat` or `TdApi.ViewMessages`, preserving unread counts,
 * read receipts, and active notifications. Allows loading at most one older batch when
 * the user presses D-pad Up at the top of the list.
 */
class ChatPreviewDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val chat: ChatModel,
    private val onOpenChat: (ChatModel) -> Unit,
    private val onMarkRead: (ChatModel) -> Unit,
    private val onToggleUnread: (ChatModel) -> Unit,
) : BaseDialog(context) {
    private val dialogScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val senderNameCache = mutableMapOf<String, String>()
    private val adapter = ChatPreviewAdapter()

    private var tvTitle: TextView? = null
    private var tvSubtitle: TextView? = null
    private var tvLoadStatus: TextView? = null
    private var tvEmpty: TextView? = null
    private var rvMessages: RecyclerView? = null
    private var layoutManager: LinearLayoutManager? = null

    private var items: List<ChatPreviewItem> = emptyList()
    private var oldestMessageId: Long = 0L
    private var olderBatchesLoaded: Int = 0
    private var hasMoreHistory: Boolean = true
    private var isLoading: Boolean = false
    private var isDismissed: Boolean = false
    private var focusedIndex: Int = -1

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onStop() {
        isDismissed = true
        dialogScope.cancel()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_chat_preview)

        tvTitle = findViewById(R.id.tv_preview_title)
        tvSubtitle = findViewById(R.id.tv_preview_subtitle)
        tvLoadStatus = findViewById(R.id.tv_preview_load_status)
        tvEmpty = findViewById(R.id.tv_preview_empty)
        rvMessages = findViewById(R.id.rv_preview_messages)

        tvTitle?.text = ChatPreviewPolicy.headerTitle(chat.title)
        tvSubtitle?.text = ChatPreviewPolicy.statusSubtitle(chat.unreadCount, chat.isMarkedUnread)

        val lm = LinearLayoutManager(context)
        layoutManager = lm
        rvMessages?.layoutManager = lm
        rvMessages?.adapter = adapter
        rvMessages?.itemAnimator = null

        val leftLabel = ChatPreviewPolicy.leftSoftkeyLabel(chat.unreadCount, chat.isMarkedUnread)
        setupSoftkeys(
            left = leftLabel,
            center = "Open Chat",
            right = "Close",
            onLeft = { handleLeftSoftkeyAction() },
            onCenter = {
                dismiss()
                onOpenChat(chat)
            },
            onRight = { dismiss() },
        )

        loadInitialBatch()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && handlePreviewDpadKey(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleLeftSoftkeyAction() {
        dismiss()
        if (chat.unreadCount > 0) {
            onMarkRead(chat)
        } else {
            onToggleUnread(chat)
        }
    }

    private fun loadInitialBatch() {
        isLoading = true
        showLoadStatus("Loading recent messages...")
        tvEmpty?.visibility = View.GONE
        dialogScope.launch {
            val rawBatch =
                telegramManager.getChatHistoryBatch(
                    chatId = chat.id,
                    fromMessageId = 0L,
                    limit = ChatPreviewPolicy.BATCH_LIMIT,
                )
            val mapped = mapMessagesChronologically(rawBatch)
            isLoading = false
            if (isDismissed) return@launch
            hideLoadStatus()

            if (mapped.isEmpty()) {
                items = emptyList()
                hasMoreHistory = false
                adapter.submitList(items)
                tvEmpty?.visibility = View.VISIBLE
                rvMessages?.visibility = View.GONE
                return@launch
            }

            oldestMessageId = rawBatch.lastOrNull()?.id ?: 0L
            hasMoreHistory = rawBatch.size >= ChatPreviewPolicy.BATCH_LIMIT && oldestMessageId != 0L
            items = mapped
            tvEmpty?.visibility = View.GONE
            rvMessages?.visibility = View.VISIBLE
            adapter.submitList(items)
            focusPosition(items.lastIndex)
        }
    }

    private fun loadOlderBatch() {
        if (!ChatPreviewPolicy.canLoadOlderBatch(olderBatchesLoaded, isLoading, hasMoreHistory, oldestMessageId)) {
            return
        }
        isLoading = true
        val anchorId = oldestMessageId
        showLoadStatus("Loading older messages...")
        dialogScope.launch {
            val rawBatch =
                telegramManager.getChatHistoryBatch(
                    chatId = chat.id,
                    fromMessageId = anchorId,
                    limit = ChatPreviewPolicy.BATCH_LIMIT,
                )
            val olderMapped = mapMessagesChronologically(rawBatch)
            isLoading = false
            olderBatchesLoaded++
            if (isDismissed) return@launch
            hideLoadStatus()

            if (rawBatch.isEmpty()) {
                hasMoreHistory = false
                return@launch
            }
            oldestMessageId = rawBatch.lastOrNull()?.id ?: oldestMessageId
            hasMoreHistory = false

            val (merged, addedCount) = ChatPreviewPolicy.prependOlderBatch(items, olderMapped)
            if (addedCount > 0) {
                items = merged
                adapter.submitList(items)
                focusPosition((addedCount - 1).coerceAtLeast(0))
            }
        }
    }

    private suspend fun mapMessagesChronologically(rawMessages: List<TdApi.Message>): List<ChatPreviewItem> {
        if (rawMessages.isEmpty()) return emptyList()
        val is24Hour = DateFormat.is24HourFormat(context)
        val chronological = rawMessages.asReversed()
        return chronological.map { msg ->
            ChatPreviewItem(
                messageId = msg.id,
                senderName = resolvePreviewSenderName(msg),
                body = ChatPreviewPolicy.formatContentSummary(msg.content),
                timestamp = formatTimeOfDay(msg.date * 1000L, is24Hour),
            )
        }
    }

    private suspend fun resolvePreviewSenderName(msg: TdApi.Message): String {
        if (msg.isOutgoing) return "You"
        val sender = msg.senderId ?: return chat.title
        val cacheKey =
            when (sender) {
                is TdApi.MessageSenderUser -> "u:${sender.userId}"
                is TdApi.MessageSenderChat -> "c:${sender.chatId}"
                else -> return chat.title
            }
        senderNameCache[cacheKey]?.let { return it }
        val resolved = telegramManager.resolveSenderName(sender).ifBlank { chat.title }
        senderNameCache[cacheKey] = resolved
        return resolved
    }

    private fun handlePreviewDpadKey(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_DPAD_UP && keyCode != KeyEvent.KEYCODE_DPAD_DOWN) {
            return false
        }
        if (items.isEmpty()) return false
        val focusedPos = focusedAdapterPosition()
        return if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            handleDpadUp(focusedPos, event.repeatCount)
        } else {
            handleDpadDown(focusedPos)
        }
    }

    private fun handleDpadUp(
        focusedPos: Int,
        repeatCount: Int,
    ): Boolean {
        when {
            focusedPos < 0 -> focusPosition(items.lastIndex)
            focusedPos > 0 -> focusPosition(focusedPos - 1)
            else -> {
                if (repeatCount == 0) {
                    loadOlderBatch()
                }
            }
        }
        return true
    }

    private fun handleDpadDown(focusedPos: Int): Boolean {
        when {
            focusedPos < 0 -> focusPosition(0)
            focusedPos < items.lastIndex -> focusPosition(focusedPos + 1)
            else -> Unit
        }
        return true
    }

    private fun focusedAdapterPosition(): Int {
        if (focusedIndex in items.indices) return focusedIndex
        val focused = currentFocus ?: window?.decorView?.findFocus()
        val vh = focused?.let { rvMessages?.findContainingViewHolder(it) }
        val pos = vh?.bindingAdapterPosition?.takeIf { it != RecyclerView.NO_POSITION }
        return pos ?: -1
    }

    private fun focusPosition(position: Int) {
        val rv = rvMessages ?: return
        if (position !in items.indices) return
        focusedIndex = position
        rv.scrollToPosition(position)
        val immediate = rv.findViewHolderForAdapterPosition(position)
        if (immediate != null) {
            immediate.itemView.requestFocus()
        } else {
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(position)
                vh?.itemView?.requestFocus()
            }
        }
    }

    private fun showLoadStatus(text: String) {
        tvLoadStatus?.text = text
        tvLoadStatus?.visibility = View.VISIBLE
    }

    private fun hideLoadStatus() {
        tvLoadStatus?.visibility = View.GONE
    }
}

private class ChatPreviewAdapter : RecyclerView.Adapter<ChatPreviewAdapter.MessageViewHolder>() {
    private var items: List<ChatPreviewItem> = emptyList()

    fun submitList(newItems: List<ChatPreviewItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): MessageViewHolder {
        val view =
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_chat_preview_message, parent, false)
        return MessageViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: MessageViewHolder,
        position: Int,
    ) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvSender: TextView = itemView.findViewById(R.id.tv_preview_sender)
        private val tvTime: TextView = itemView.findViewById(R.id.tv_preview_time)
        private val tvBody: TextView = itemView.findViewById(R.id.tv_preview_body)

        fun bind(item: ChatPreviewItem) {
            tvSender.text = item.senderName
            tvTime.text = item.timestamp
            tvBody.text = item.body
        }
    }
}
