package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAction
import com.teleflip.app.accessibility.AccessibilityActionListener
import com.teleflip.app.accessibility.AccessibilityActionManager
import com.teleflip.app.model.ChatMetadataPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatUnreadCountsLabel
import com.teleflip.app.model.MessageSenderLabel

class ChatListAdapter(
    private val onChatFocused: ((ChatModel) -> Unit)? = null,
    private val onChatAction: ((actionId: Int, chat: ChatModel) -> Boolean)? = null,
    private val onChatSelected: (ChatModel) -> Unit = {},
    private val onChatLongPressed: ((ChatModel) -> Unit)? = null,
) : RecyclerView.Adapter<ChatListAdapter.ChatViewHolder>() {
    var extraAccessibilityActions: ((ChatModel) -> List<AccessibilityAction<ChatModel>>)? = null
    private val differ = BoundedListDiffer(this, ChatDiffCallback())
    private var isSelectionMode: Boolean = false
    private var selectedChatIds: Set<Long> = emptySet()

    private val chatAccessibilityActionListener =
        AccessibilityActionListener<ChatModel> { actionId, item ->
            if (actionId == R.id.action_chat_open) {
                onChatSelected(item)
                true
            } else {
                onChatAction?.invoke(actionId, item) ?: false
            }
        }

    val currentList: List<ChatModel>
        get() = differ.currentList

    override fun getItemCount(): Int = currentList.size

    private fun getItem(position: Int): ChatModel = currentList[position]

    private val focusRestorer = RecyclerViewFocusRestorer()

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        focusRestorer.onAttachedToRecyclerView(recyclerView)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        super.onDetachedFromRecyclerView(recyclerView)
        focusRestorer.onDetachedFromRecyclerView(recyclerView)
    }

    fun submitList(newItems: List<ChatModel>?) {
        submitList(newItems, null)
    }

    fun submitList(
        newItems: List<ChatModel>?,
        commitCallback: Runnable?,
    ) {
        val rv = focusRestorer.attachedRecyclerView
        var focusedChatId: Long? = null
        var oldPos = -1

        if (rv != null && rv.hasFocus()) {
            val focusedChild = rv.focusedChild
            if (focusedChild != null) {
                oldPos = rv.getChildAdapterPosition(focusedChild)
                if (oldPos in 0 until currentList.size) {
                    focusedChatId = getItem(oldPos)?.id
                }
            }
        }

        differ.submitList(
            newItems,
            Runnable {
                if (rv != null && focusedChatId != null) {
                    val list = currentList
                    var targetPos = list.indexOfFirst { it.id == focusedChatId }
                    if (targetPos == -1 && list.isNotEmpty() && oldPos != -1) {
                        targetPos = oldPos.coerceIn(0, list.size - 1)
                    }

                    if (targetPos != -1 && list.isNotEmpty()) {
                        focusRestorer.restoreFocusTo(rv, targetPos)
                    }
                }
                commitCallback?.run()
            },
        )
    }

    fun getItemAt(position: Int): ChatModel? {
        return if (position in 0 until currentList.size) getItem(position) else null
    }

    fun getPositionForChatId(chatId: Long): Int {
        return currentList.indexOfFirst { it.id == chatId }
    }

    fun setSelectionState(
        selectionMode: Boolean,
        selectedIds: Set<Long>,
    ) {
        val nextIds = selectedIds.toSet()
        val modeChanged = isSelectionMode != selectionMode
        val oldIds = selectedChatIds
        if (!modeChanged && oldIds == nextIds) return
        isSelectionMode = selectionMode
        selectedChatIds = nextIds
        if (modeChanged) {
            if (itemCount > 0) {
                notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
            }
            return
        }
        val changedIds = (oldIds - nextIds) + (nextIds - oldIds)
        for (chatId in changedIds) {
            val pos = getPositionForChatId(chatId)
            if (pos != RecyclerView.NO_POSITION) {
                notifyItemChanged(pos, PAYLOAD_SELECTION)
            }
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ChatViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.view_chat_item, parent, false)
        return ChatViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ChatViewHolder,
        position: Int,
    ) {
        holder.bind(getItem(position), position)
    }

    override fun onBindViewHolder(
        holder: ChatViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.isEmpty()) {
            super.onBindViewHolder(holder, position, payloads)
            return
        }
        var mask = 0
        var hasKnownPayload = false
        var hasSelectionPayload = false
        for (payload in payloads) {
            if (payload == PAYLOAD_SELECTION) {
                hasSelectionPayload = true
            } else if (payload is Int && (payload and ChatDiffCallback.PAYLOAD_ALL) != 0) {
                mask = mask or payload
                hasKnownPayload = true
            }
        }
        if (!hasKnownPayload && !hasSelectionPayload) {
            super.onBindViewHolder(holder, position, payloads)
            return
        }
        val chat = getItem(position)
        if (hasKnownPayload) {
            holder.bindPartial(chat, mask)
        }
        if (hasSelectionPayload) {
            holder.bindSelection(chat)
        }
    }

    override fun onViewRecycled(holder: ChatViewHolder) {
        super.onViewRecycled(holder)
        holder.clearBoundChat()
        holder.clearImage()
        AccessibilityActionManager.clearActions(holder.itemView)
    }

    inner class ChatViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvShortcut: TextView = itemView.findViewById(R.id.tv_shortcut_num)
        private val tvSelectionCheckbox: TextView? = itemView.findViewById(R.id.tv_selection_checkbox)
        private val ivAvatar: ImageView = itemView.findViewById(R.id.iv_avatar)
        private val tvAvatar: TextView = itemView.findViewById(R.id.tv_avatar)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_chat_title)
        private val tvStarBadge: TextView = itemView.findViewById(R.id.tv_star_badge)
        private val tvMuteBadge: TextView? = itemView.findViewById(R.id.tv_mute_badge)
        private val tvPinBadge: TextView? = itemView.findViewById(R.id.tv_pin_badge)
        private val tvTime: TextView = itemView.findViewById(R.id.tv_chat_time)
        private val tvLastMsg: TextView = itemView.findViewById(R.id.tv_last_message)
        private val tvUnread: TextView = itemView.findViewById(R.id.tv_unread_count)

        private var boundChat: ChatModel? = null

        init {
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundChat?.let { onChatFocused?.invoke(it) }
                }
            }

            itemView.setOnClickListener {
                boundChat?.let { onChatSelected(it) }
            }

            itemView.setOnLongClickListener {
                val callback = onChatLongPressed ?: return@setOnLongClickListener false
                val chat = boundChat ?: return@setOnLongClickListener false
                callback.invoke(chat)
                true
            }
        }

        fun bind(
            chat: ChatModel,
            position: Int,
        ) {
            boundChat = chat
            val context = itemView.context
            ivAvatar.contentDescription = ContentDescriptionFormatter.getAvatarDescription(context, chat.title)

            // Keypad shortcut 1-9
            if (position < 9) {
                tvShortcut.visibility = View.VISIBLE
                tvShortcut.text = context.getString(R.string.ui_number_format, position + 1)
            } else {
                tvShortcut.visibility = View.INVISIBLE
            }

            // Render photo avatar or fallback to colored letter initials
            ivAvatar.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvAvatar)

            tvTitle.text = formatChatTitle(chat)
            tvStarBadge.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
            tvMuteBadge?.visibility = if (chat.isMuted) View.VISIBLE else View.GONE

            val showPinOrFolder = chat.isPinned || chat.folderName.isNotBlank() || chat.isArchived
            tvPinBadge?.visibility = if (showPinOrFolder) View.VISIBLE else View.GONE
            tvPinBadge?.text =
                when {
                    chat.isPinned -> "📌"
                    chat.isArchived -> "📦"
                    chat.folderName.isNotBlank() -> "📁"
                    else -> ""
                }

            bindMeta(chat)
            bindLastMessage(chat)
            bindUnreadBadge(chat)
            bindSelection(chat)

            AccessibilityActionManager.bindActions(
                itemView,
                chat,
                chatAccessibilityActionListener,
                extraAccessibilityActions?.invoke(chat).orEmpty(),
            )
        }

        fun bindSelection(chat: ChatModel) {
            boundChat = chat
            val isSelected = isSelectionMode && chat.id in selectedChatIds
            itemView.isActivated = isSelected
            tvSelectionCheckbox?.visibility = if (isSelectionMode) View.VISIBLE else View.GONE
            tvSelectionCheckbox?.text = if (isSelected) "✓" else ""
            tvSelectionCheckbox?.setBackgroundResource(
                if (isSelected) {
                    R.drawable.bg_selection_checkbox_checked
                } else {
                    R.drawable.bg_selection_checkbox_unchecked
                },
            )
            itemView.contentDescription =
                if (isSelectionMode) {
                    "${chat.title}, ${if (isSelected) "selected" else "not selected"}"
                } else {
                    null
                }
        }

        fun bindPartial(
            chat: ChatModel,
            payloadMask: Int,
        ) {
            boundChat = chat
            if ((payloadMask and ChatDiffCallback.PAYLOAD_TIME) != 0) {
                bindMeta(chat)
            }
            if ((payloadMask and ChatDiffCallback.PAYLOAD_PREVIEW) != 0) {
                bindLastMessage(chat)
            }
            if ((payloadMask and ChatDiffCallback.PAYLOAD_UNREAD) != 0) {
                bindUnreadBadge(chat)
            }
            AccessibilityActionManager.bindActions(
                itemView,
                chat,
                chatAccessibilityActionListener,
                extraAccessibilityActions?.invoke(chat).orEmpty(),
            )
        }

        private fun bindLastMessage(chat: ChatModel) {
            val context = itemView.context
            when {
                chat.activeChatAction.isNotBlank() -> {
                    tvLastMsg.text = chat.activeChatAction
                    tvLastMsg.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextAccent))
                }
                chat.draftText.isNotBlank() -> {
                    tvLastMsg.text = tvLastMsg.context.getString(R.string.ui_chatlistadapter_draft, chat.draftText)
                    tvLastMsg.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfFocusGold))
                }
                else -> {
                    tvLastMsg.text = chat.lastMessage
                    tvLastMsg.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextSecondary))
                }
            }
        }

        private fun bindUnreadBadge(chat: ChatModel) {
            val hasUnreadBadge =
                chat.unreadCount > 0 ||
                    chat.isMarkedUnread ||
                    ChatUnreadCountsLabel.hasAny(
                        chat.unreadMentionCount,
                        chat.unreadReactionCount,
                        chat.unreadPollVoteCount,
                    )
            if (hasUnreadBadge) {
                tvUnread.visibility = View.VISIBLE
                tvUnread.text = if (chat.unreadCount > 0) chat.unreadCount.toString() else "•"
            } else {
                tvUnread.visibility = View.GONE
            }
            tvUnread.contentDescription =
                ChatUnreadCountsLabel.contentDescription(
                    chat.unreadMentionCount,
                    chat.unreadReactionCount,
                    chat.unreadPollVoteCount,
                )?.resolve(itemView.context)
        }

        private fun bindMeta(chat: ChatModel) {
            val warning = ChatMetadataPolicy.criticalWarning(chat)
            val senderSuffix =
                if (warning == null) {
                    MessageSenderLabel.metaSuffix(chat.hasMessageSenderChoice, chat.messageSenderName)?.resolve(itemView.context)
                } else {
                    null
                }
            val metaSuffix = warning?.suffix?.resolve(itemView.context) ?: senderSuffix.orEmpty()
            tvTime.text =
                when {
                    chat.time.isBlank() -> metaSuffix.removePrefix(" · ")
                    metaSuffix.isEmpty() -> chat.time
                    else -> chat.time + metaSuffix
                }
            val timeColorAttr =
                if (warning?.isAlert == true) R.attr.tfTextError else R.attr.tfTextSecondary
            tvTime.setTextColor(ThemeApplier.resolveColor(itemView.context, timeColorAttr))
            val baseDescription = ChatMetadataPolicy.timeContentDescription(chat)?.resolve(itemView.context)
            val senderDescription =
                if (warning == null) {
                    MessageSenderLabel.contentDescription(chat.hasMessageSenderChoice, chat.messageSenderName)?.resolve(itemView.context)
                } else {
                    null
                }
            tvTime.contentDescription =
                when {
                    senderDescription == null -> baseDescription
                    baseDescription.isNullOrBlank() -> senderDescription
                    else -> "$baseDescription, $senderDescription"
                }
        }

        fun clearBoundChat() {
            boundChat = null
        }

        fun clearImage() {
            ivAvatar.clearCoilImage()
        }
    }

    companion object {
        const val PAYLOAD_SELECTION = "chat_selection_state"
    }
}

internal fun formatChatTitle(chat: ChatModel): String =
    when {
        !chat.isSecretChat && !chat.isForum -> chat.title
        chat.isSecretChat && chat.isForum -> "🔒 🧵 ${chat.title}"
        chat.isSecretChat -> "🔒 ${chat.title}"
        else -> "🧵 ${chat.title}"
    }
