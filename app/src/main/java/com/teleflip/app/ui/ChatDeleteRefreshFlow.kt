package com.teleflip.app.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the delete/refresh/logout flow reads. */
class ChatDeleteRefreshState(
    val currentScreen: () -> Screen,
    val activeChat: () -> ChatModel?,
    val telegramManager: () -> TelegramManager,
    val pendingUndoController: () -> PendingActionUndoController,
    val chatListAdapter: () -> ChatListAdapter?,
    val messageAdapter: () -> MessageAdapter?,
)

/** MainActivity actions the delete/refresh/logout flow calls back into. */
class ChatDeleteRefreshActions(
    val commitActiveInputEngines: () -> Unit,
    val showChatListScreen: () -> Unit,
    val filterChatsForCurrentTab: (List<ChatModel>) -> List<ChatModel>,
    val onChatListUpdated: (List<ChatModel>) -> Unit = {},
    val focusSelectedTabView: () -> Unit = {},
)

/**
 * Delete-chat prompt (pending-undo schedule), visible chat/message
 * refresh and logout. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 55); the stubs there delegate here, and live state
 * plus actions arrive as providers so constructing this holder
 * forces nothing early.
 */
class ChatDeleteRefreshFlow(
    private val activity: AppCompatActivity,
    private val state: ChatDeleteRefreshState,
    private val actions: ChatDeleteRefreshActions,
) {
    fun showDeleteChatDialog(chat: ChatModel) {
        actions.commitActiveInputEngines()
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.DELETE_CHAT)
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = { scope ->
                if (state.currentScreen() == Screen.CONVERSATION && state.activeChat()?.id == chat.id) {
                    actions.showChatListScreen()
                }
                state.pendingUndoController().schedule(
                    PendingUndoAction.DeleteChat(
                        chatId = chat.id,
                        chatTitle = chat.title,
                        chatType = chat.chatType,
                        isSecretChat = chat.isSecretChat,
                        secretChatId = chat.secretChatId,
                        revoke = scope.revoke,
                        deleteForAllMembers = scope.deleteForAllMembers,
                    ),
                )
                refreshVisibleChats()
            },
        ).show()
    }

    fun refreshVisibleChats() {
        if (state.currentScreen() != Screen.CHAT_LIST) return
        val allChats = state.telegramManager().chats.value
        actions.onChatListUpdated(allChats)
        val filtered = actions.filterChatsForCurrentTab(allChats)
        state.chatListAdapter()?.submitList(filtered)
        val emptyView = activity.findViewById<View>(R.id.layout_empty_state)
        emptyView?.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        if (filtered.isEmpty()) {
            actions.focusSelectedTabView()
        }
    }

    fun refreshVisibleConversationMessages(chatId: Long) {
        if (state.currentScreen() != Screen.CONVERSATION || state.activeChat()?.id != chatId) return
        val chat = state.activeChat() ?: return
        val undoController = state.pendingUndoController()
        val rawList =
            if (undoController.isHistoryHidden(chatId)) {
                emptyList()
            } else {
                state.telegramManager().messages.value[chatId] ?: emptyList()
            }
        val topicList =
            if (chat.isForum && chat.activeTopicId != 0L) {
                rawList.filter { ForumTopicNavPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
            } else {
                rawList
            }
        val hiddenMessageId = undoController.hiddenMessageIdForChat(chatId)
        val list =
            if (hiddenMessageId != null) {
                topicList.filterNot { it.id == hiddenMessageId }
            } else {
                topicList
            }
        state.messageAdapter()?.submitList(list)
        val progressView = activity.findViewById<View>(R.id.progress_messages)
        val emptyView = activity.findViewById<View>(R.id.layout_messages_empty)
        progressView?.visibility = View.GONE
        emptyView?.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    fun showLogoutConfirmationDialog(
        onAfterLogout: () -> Unit = {},
        onCancel: (() -> Unit)? = null,
    ) {
        actions.commitActiveInputEngines()
        val spec = ChatDeletionPolicy.buildLogoutSpec()
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = {
                performLogout()
                onAfterLogout()
            },
            onCancel = onCancel,
        ).show()
    }

    fun performLogout() {
        state.pendingUndoController().commitPendingImmediately()
        state.telegramManager().logOut()
    }
}
