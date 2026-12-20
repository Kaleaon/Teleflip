package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Live view getters for [UnreadJumpBarFlow]; views are re-bound on every
 * conversation render so they are read through providers rather than cached.
 */
class UnreadJumpBarViews(
    val layoutUnreadJumpBar: () -> View?,
    val btnJumpUnreadMention: () -> Button?,
    val btnJumpUnreadReaction: () -> Button?,
    val messageAdapter: () -> MessageAdapter?,
)

/**
 * Host callbacks [UnreadJumpBarFlow] needs back into `MainActivity`.
 */
interface UnreadJumpBarHost {
    fun isActiveConversation(chatId: Long): Boolean

    fun focusConversationMessage(messageId: Long)

    fun restoreFocusAfterPillHidden()

    fun showToast(
        message: String,
        isError: Boolean = false,
    )
}

/**
 * Manages the in-chat unread mention (`@ <count>`) and unread reaction
 * (`♡ <count>`) jump bar above the compose box: live visibility/badge
 * rendering, jumping to cached or uncached unread messages via TDLib,
 * marking jumped messages viewed (including outbound messages so TDLib
 * clears unread reactions), bulk-clearing all mentions/reactions, and
 * restoring D-pad focus whenever a focused pill hides.
 */
class UnreadJumpBarFlow(
    private val telegramManager: TelegramManager,
    private val views: UnreadJumpBarViews,
    private val host: UnreadJumpBarHost,
    private val onUnreadJumpCountsChanged: ((Int, Int) -> Unit)? = null,
) {
    private var latestChat: ChatModel? = null

    fun bindClickListeners(chat: ChatModel) {
        views.btnJumpUnreadMention()?.setOnClickListener {
            jumpToNextUnreadMention(currentChatFor(chat))
        }
        views.btnJumpUnreadReaction()?.setOnClickListener {
            jumpToNextUnreadReaction(currentChatFor(chat))
        }
    }

    fun updateUnreadJumpBar(chat: ChatModel) {
        latestChat = chat
        val mentionCount = chat.unreadMentionCount.coerceAtLeast(0)
        val reactionCount = chat.unreadReactionCount.coerceAtLeast(0)
        if (onUnreadJumpCountsChanged != null) {
            onUnreadJumpCountsChanged.invoke(mentionCount, reactionCount)
            return
        }
        val mentionPill = views.btnJumpUnreadMention()
        val reactionPill = views.btnJumpUnreadReaction()
        val mentionHadFocus = mentionCount == 0 && mentionPill?.hasFocus() == true
        val reactionHadFocus = reactionCount == 0 && reactionPill?.hasFocus() == true

        updatePill(
            pill = mentionPill,
            count = mentionCount,
            label = "@ $mentionCount",
            description = "Jump to unread mention, $mentionCount remaining",
        )
        updatePill(
            pill = reactionPill,
            count = reactionCount,
            label = "♡ $reactionCount",
            description = "Jump to unread reaction, $reactionCount remaining",
        )

        views.layoutUnreadJumpBar()?.visibility =
            if (mentionCount > 0 || reactionCount > 0) View.VISIBLE else View.GONE

        if (mentionHadFocus || reactionHadFocus) {
            host.restoreFocusAfterPillHidden()
        }
    }

    fun jumpToNextUnreadMention(chat: ChatModel) {
        telegramManager.findNextUnreadMention(chat.id) { messageId ->
            handleJumpTarget(chat, messageId, "No unread mentions")
        }
    }

    fun jumpToNextUnreadReaction(chat: ChatModel) {
        telegramManager.findNextUnreadReaction(chat.id) { messageId ->
            handleJumpTarget(chat, messageId, "No unread reactions")
        }
    }

    fun clearAllMentions(chat: ChatModel) {
        val current = currentChatFor(chat)
        telegramManager.readAllChatMentions(current.id)
        updateUnreadJumpBar(current.copy(unreadMentionCount = 0))
    }

    fun clearAllReactions(chat: ChatModel) {
        val current = currentChatFor(chat)
        telegramManager.readAllChatReactions(current.id)
        updateUnreadJumpBar(current.copy(unreadReactionCount = 0))
    }

    private fun currentChatFor(fallback: ChatModel): ChatModel = latestChat?.takeIf { it.id == fallback.id } ?: fallback

    private fun updatePill(
        pill: Button?,
        count: Int,
        label: String,
        description: String,
    ) {
        if (pill == null) return
        if (count > 0) {
            pill.text = label
            pill.contentDescription = description
            pill.visibility = View.VISIBLE
        } else {
            pill.visibility = View.GONE
        }
    }

    private fun handleJumpTarget(
        chat: ChatModel,
        messageId: Long?,
        emptyMessage: String,
    ) {
        if (!host.isActiveConversation(chat.id)) return
        if (messageId == null) {
            host.showToast(emptyMessage, false)
            return
        }
        val pos = views.messageAdapter()?.getPositionForMessageId(messageId) ?: -1
        if (pos >= 0) {
            host.focusConversationMessage(messageId)
            markJumpedMessageViewed(chat, messageId)
        } else {
            telegramManager.jumpToMessage(chat.id, messageId) { found ->
                if (!host.isActiveConversation(chat.id)) return@jumpToMessage
                if (!found) {
                    host.showToast("That message is no longer available", true)
                    return@jumpToMessage
                }
                host.focusConversationMessage(messageId)
                markJumpedMessageViewed(chat, messageId)
            }
        }
    }

    private fun markJumpedMessageViewed(
        chat: ChatModel,
        messageId: Long,
    ) {
        telegramManager.markMessagesAsRead(
            chatId = chat.id,
            messageIds = longArrayOf(messageId),
            forceRead = true,
            forumTopicId = chat.activeTopicId,
        )
    }
}
