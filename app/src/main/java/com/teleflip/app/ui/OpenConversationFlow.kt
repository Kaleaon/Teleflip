package com.teleflip.app.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DirectMessagesPolicy
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.ForumTopicRecallPolicy
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SavedMessagesRecallPolicy
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.storage.ForumTopicMemory
import com.teleflip.app.storage.SavedMessagesMemory
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the open-conversation flow reads. */
class OpenConversationState(
    val currentFocus: () -> View?,
    val rvChats: () -> RecyclerView?,
    val chatListAdapter: () -> ChatListAdapter?,
    val telegramManager: () -> TelegramManager,
    val forumTopicDialogs: () -> ForumTopicDialogs,
    val savedMessagesDialogs: () -> SavedMessagesDialogs? = { null },
    val directMessagesTopicDialogs: () -> DirectMessagesTopicDialogs? = { null },
)

/** MainActivity actions the open-conversation flow calls back into. */
class OpenConversationActions(
    val navigateToConversation: (() -> Unit) -> Unit,
    val renderConversation: (ChatModel, Long?) -> Unit,
)

/**
 * Focused/top chat lookup and the open-conversation funnel
 * (notification cancel, forum-topic entry routing). Extracted
 * verbatim from `MainActivity` (CODE-01 slice 57); the stubs
 * there delegate here, and live state plus actions arrive as
 * providers so constructing this holder forces nothing early.
 */
class OpenConversationFlow(
    private val activity: AppCompatActivity,
    private val state: OpenConversationState,
    private val actions: OpenConversationActions,
) {
    fun getFocusedOrTopChat(): ChatModel? {
        val focusedView = state.currentFocus()
        val rv = state.rvChats()
        if (focusedView != null && rv != null) {
            val itemView = rv.findContainingItemView(focusedView)
            if (itemView != null) {
                val pos = rv.getChildAdapterPosition(itemView)
                if (pos != RecyclerView.NO_POSITION) {
                    return state.chatListAdapter()?.getItemAt(pos)
                }
            }
        }
        return state.chatListAdapter()?.getItemAt(0)
    }

    fun openConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
        forceConversation: Boolean = false,
    ) {
        // Joe-reported 1.0.7 bug (e): tapping a notification didn't
        // clear it. The notification's own auto-cancel is defeated
        // whenever a TDLib replay re-posts it after the tap, so opening
        // the chat cancels its notification outright — this is the one
        // funnel every open path runs through (chat list, notification
        // tap, deep link, passcode restore), so it also covers the
        // cold-start race where the replay lands before the open.
        NotificationHelper.cancelMessageNotification(activity, chat.id)
        // Forum supergroups open on their topic list until a topic
        // is chosen (Joe, Dec 10 2026) instead of one flattened
        // chat; target messages and the explicit all-topics row
        // (forceConversation) go straight to the conversation.
        // Slice 4: a remembered last topic reopens directly, so
        // returning to the group lands where Joe left off; Back
        // from there returns to the topic list.
        if (!forceConversation &&
            ForumTopicNavPolicy.entryFor(
                isForum = chat.isForum,
                activeTopicId = chat.activeTopicId,
                hasTargetMessage = targetMessageId != null,
            ) == ForumTopicNavPolicy.Entry.TOPIC_LIST
        ) {
            val remembered =
                ForumTopicRecallPolicy.reopenTopic(
                    isForum = chat.isForum,
                    activeTopicId = chat.activeTopicId,
                    hasTargetMessage = targetMessageId != null,
                    remembered = ForumTopicMemory.remembered(activity, chat.id),
                )
            if (remembered == null) {
                state.forumTopicDialogs().showForumTopicsMenu(chat)
                return
            }
            state.telegramManager().selectForumTopic(chat.id, remembered.topicId, remembered.name)
            actions.navigateToConversation {
                actions.renderConversation(
                    chat.copy(
                        isForum = true,
                        activeTopicId = remembered.topicId,
                        activeTopicName = remembered.name,
                    ),
                    targetMessageId,
                )
            }
            return
        }
        if (!forceConversation &&
            DirectMessagesPolicy.shouldOpenTopicsInbox(
                isAdministeredDirectMessagesGroup = chat.isAdministeredDirectMessagesGroup,
                activeTopicId = chat.activeTopicId,
                hasTargetMessage = targetMessageId != null,
            )
        ) {
            val dmDialogs = state.directMessagesTopicDialogs()
            if (dmDialogs != null) {
                dmDialogs.showTopicsInbox(chat)
                return
            }
        }
        if (shouldInterceptSavedMessages(chat, targetMessageId, forceConversation) && handleSavedMessagesEntry(chat)) {
            return
        }
        actions.navigateToConversation {
            actions.renderConversation(chat, targetMessageId)
        }
    }

    private fun shouldInterceptSavedMessages(
        chat: ChatModel,
        targetMessageId: Long?,
        forceConversation: Boolean,
    ): Boolean = !forceConversation && targetMessageId == null && isSavedMessages(chat)

    private fun isSavedMessages(chat: ChatModel): Boolean = chat.isSavedMessages || state.telegramManager().isSavedMessagesChat(chat.id)

    private fun handleSavedMessagesEntry(chat: ChatModel): Boolean {
        val dialogs = state.savedMessagesDialogs() ?: return false
        val remembered = SavedMessagesMemory.remembered(activity)
        if (remembered == null || remembered.mode == SavedMessagesRecallPolicy.Mode.HUB) {
            dialogs.showSavedMessagesHub(chat)
            return true
        }
        when (remembered.mode) {
            SavedMessagesRecallPolicy.Mode.ALL -> {
                state.telegramManager().clearActiveSavedMessagesFilter()
            }
            SavedMessagesRecallPolicy.Mode.TOPIC -> {
                state.telegramManager().setActiveSavedMessagesFilter(
                    SavedMessagesFilter(
                        topicId = remembered.topicId,
                        topicTitle = remembered.topicTitle,
                    ),
                )
                state.telegramManager().loadSavedMessagesTopicHistory(remembered.topicId)
            }
            SavedMessagesRecallPolicy.Mode.HUB -> Unit
        }
        return false
    }
}
