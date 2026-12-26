package com.teleflip.app.ui

import android.text.format.DateFormat
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleCoroutineScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DirectMessagesPolicy
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.telegram.PresenceUpdatePolicy
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.userStatusText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Conversation header presence plus bounded read-marking for the
 * open chat: the peer's live status line, topic-filtered visible
 * messages, and the watermark that keeps ViewMessages sends to
 * fresh inbound ids only. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 45); delegating stubs there keep every call site
 * unchanged, and live state arrives as providers so constructing
 * this holder forces nothing early.
 */
@Suppress("LongParameterList")
class ConversationPresenceReadFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: () -> TelegramManager,
    private val scope: () -> LifecycleCoroutineScope,
    private val currentScreen: () -> Screen,
    private val activeChat: () -> ChatModel?,
    private val tvConvSubtitle: () -> TextView?,
    private val rvMessages: () -> RecyclerView? = { null },
    private val messageAdapter: () -> MessageAdapter? = { null },
    private val focusedMessageId: () -> Long? = { null },
) {
    private var conversationStatusJob: Job? = null

    // Read-mark watermark for the open conversation (Dec 9 OOM):
    // ids at or below it were already sent to ViewMessages, so the
    // collector does not rebuild/re-send the whole history's ids on
    // every emission. Reset when a different chat is marked.
    private var readMarkChatId: Long = 0L
    private var readMarkWatermark: Long = 0L

    /** Stop the presence collector (leaving the conversation). */
    fun cancelStatusUpdates() {
        conversationStatusJob?.cancel()
        conversationStatusJob = null
    }

    /** Forget the watermark (fresh open re-marks by hand-unread). */
    fun resetReadMark() {
        readMarkChatId = 0L
        readMarkWatermark = 0L
    }

    /**
     * Presence line for the conversation header. A direct chat shows the
     * peer's real status ("Online", "Last seen yesterday at 21:30"); blank
     * while the status is still unknown, filled in by
     * [startConversationStatusUpdates] once TDLib answers.
     */
    fun conversationStatusText(chat: ChatModel): String {
        if (chat.chatType != ChatType.DIRECT) return ""
        val userId = telegramManager().getDirectChatUserId(chat.id) ?: return ""
        return telegramManager().getUserStatus(userId)?.let { userStatusText(it, is24Hour = DateFormat.is24HourFormat(activity)) } ?: ""
    }

    /**
     * Static or presence-based subtitle when no live peer chat action is active.
     */
    fun baseConversationSubtitle(chat: ChatModel): String =
        when {
            chat.isSecretChat -> {
                val ttl = if (chat.selfDestructTimerSec > 0) " • ⏱️ ${chat.selfDestructTimerSec}s TTL" else ""
                "🔒 Secret Chat (E2E)$ttl"
            }
            chat.isSavedMessages || telegramManager().isSavedMessagesChat(chat.id) -> {
                SavedMessagesPolicy.conversationSubtitle(telegramManager().activeSavedMessagesFilter.value)
            }
            chat.isAdministeredDirectMessagesGroup && chat.activeTopicName.isNotBlank() ->
                "💬 Direct Message: ${chat.activeTopicName}"
            chat.isForum && chat.activeTopicName.isNotBlank() -> "🧵 Topic: ${chat.activeTopicName}"
            chat.chatType == ChatType.CHANNEL -> "Channel"
            chat.chatType == ChatType.GROUP -> "Group"
            chat.chatType == ChatType.BOT -> "Bot"
            else -> conversationStatusText(chat)
        }

    /**
     * Header subtitle for [chat]: degraded connection states take priority over
     * peer chat actions and presence; once online, active peer chat action
     * (filtered by forum topic when inside a topic) takes priority over
     * presence or static labels.
     */
    fun conversationHeaderSubtitle(chat: ChatModel): String {
        val connectionStatus = telegramManager().connectionState.value
        if (ConnectionStatusPolicy.isDegraded(connectionStatus)) {
            return connectionStatus
        }
        val topicId = if (chat.isForum) chat.activeTopicId else 0L
        val activeAction = telegramManager().getActiveChatAction(chat.id, topicId)
        return activeAction.ifBlank { baseConversationSubtitle(chat) }
    }

    private fun updateSubtitleIfChanged(chat: ChatModel) {
        val subtitleView = tvConvSubtitle() ?: return
        val newSubtitle = conversationHeaderSubtitle(chat)
        if (subtitleView.text?.toString() != newSubtitle) {
            subtitleView.text = newSubtitle
        }
    }

    /**
     * Keep the conversation header's connection state, presence, and live
     * chat-action line up to date while the chat is open: collects
     * [TelegramManager.connectionState] and [TelegramManager.chatActions] for
     * all chat types and [TelegramManager.userStatuses] for direct chats.
     */
    fun startConversationStatusUpdates(chat: ChatModel) {
        conversationStatusJob?.cancel()
        conversationStatusJob = null
        val directUserId =
            if (chat.chatType == ChatType.DIRECT) {
                telegramManager().getDirectChatUserId(chat.id)
            } else {
                null
            }
        conversationStatusJob =
            scope().launch {
                activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    launch {
                        telegramManager().connectionState.collect {
                            if (currentScreen() == Screen.CONVERSATION && activeChat()?.id == chat.id) {
                                updateSubtitleIfChanged(chat)
                            }
                        }
                    }
                    launch {
                        telegramManager()
                            .chatActions
                            .map { actions -> actions[chat.id].orEmpty() }
                            .distinctUntilChanged()
                            .collect {
                                if (currentScreen() == Screen.CONVERSATION && activeChat()?.id == chat.id) {
                                    updateSubtitleIfChanged(chat)
                                }
                            }
                    }
                    if (directUserId != null) {
                        launch {
                            telegramManager()
                                .userStatuses
                                .map { statuses -> statuses[directUserId] }
                                .distinctUntilChanged(PresenceUpdatePolicy::equivalentOrNull)
                                .collect { status ->
                                    if (status != null &&
                                        currentScreen() == Screen.CONVERSATION &&
                                        activeChat()?.id == chat.id
                                    ) {
                                        updateSubtitleIfChanged(chat)
                                    }
                                }
                        }
                    }
                }
            }
        if (directUserId != null) {
            telegramManager().refreshUserStatus(directUserId)
        }
    }

    /** Messages visible in [chat]'s active topic or Saved Messages scope. */
    fun visibleTopicMessages(
        chat: ChatModel,
        rawList: List<MessageModel>,
    ): List<MessageModel> {
        val isSavedScoped =
            (chat.isSavedMessages || telegramManager().isSavedMessagesChat(chat.id)) &&
                telegramManager().activeSavedMessagesFilter.value.isActive
        return when {
            isSavedScoped -> telegramManager().savedMessagesScopedMessages.value
            chat.isAdministeredDirectMessagesGroup && chat.activeTopicId != 0L ->
                rawList.filter { DirectMessagesPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
            chat.isForum && chat.activeTopicId != 0L ->
                rawList.filter { ForumTopicNavPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
            else -> rawList
        }
    }

    /**
     * Mark the open conversation's unread messages as read — but only
     * when the conversation is actually on screen in a resumed
     * activity (ChatReadGate). Called from the messages collector on
     * every emission and from onResume for messages that arrived while
     * backgrounded. Joe-reported 1.0.7 bug (d): without the resumed
     * check, the collector marked messages read while the app was
     * backgrounded with a conversation open.
     */
    fun markVisibleConversationRead() {
        val chat = activeChat() ?: return
        val mayMarkRead =
            ChatReadGate.shouldMarkAsRead(
                isConversationScreen = currentScreen() == Screen.CONVERSATION,
                isActivityResumed = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            )
        if (!mayMarkRead) return
        val rawList = telegramManager().messages.value[chat.id] ?: return
        val visibleMsgs = visibleTopicMessages(chat, rawList)
        val lm = rvMessages()?.layoutManager as? LinearLayoutManager
        val lastVisiblePos = lm?.findLastVisibleItemPosition() ?: -1
        val focusedId = focusedMessageId()
        val focusedPos =
            if (focusedId != null) {
                messageAdapter()?.getPositionForMessageId(focusedId) ?: -1
            } else {
                -1
            }
        val readCount = ChatReadGate.visibleReadCount(visibleMsgs.size, lastVisiblePos, focusedPos)
        if (readCount <= 0) return
        markReadBoundedCount(chat.id, visibleMsgs, readCount, chat.activeTopicId)
    }

    /**
     * Explicitly mark all loaded visible topic messages up to the newest
     * message as read (e.g. when the user activates Jump to Bottom), still
     * enforcing [ChatReadGate.shouldMarkAsRead] and [ChatReadGate.MAX_IDS_PER_MARK].
     */
    fun markVisibleConversationReadToBottom() {
        val chat = activeChat() ?: return
        val mayMarkRead =
            ChatReadGate.shouldMarkAsRead(
                isConversationScreen = currentScreen() == Screen.CONVERSATION,
                isActivityResumed = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            )
        if (!mayMarkRead) return
        val rawList = telegramManager().messages.value[chat.id] ?: return
        val visibleMsgs = visibleTopicMessages(chat, rawList)
        markReadBoundedCount(chat.id, visibleMsgs, visibleMsgs.size, chat.activeTopicId)
    }

    /**
     * Send one bounded ViewMessages for the fresh inbound ids in
     * [list] (see ChatReadGate.idsToMarkRead) and advance the
     * watermark past them. Replaces building a LongArray of every
     * inbound id in the loaded history on every emission — the
     * allocation that OOM-crashed on the Schok's 48 MiB heap.
     */
    fun markReadBounded(
        chatId: Long,
        list: List<MessageModel>,
        forumTopicId: Long = 0L,
    ) {
        markReadBoundedCount(chatId, list, list.size, forumTopicId)
    }

    private fun markReadBoundedCount(
        chatId: Long,
        list: List<MessageModel>,
        count: Int,
        forumTopicId: Long,
    ) {
        if (chatId != readMarkChatId) {
            readMarkChatId = chatId
            readMarkWatermark = 0L
        }
        val boundedCount = count.coerceIn(0, list.size)
        if (boundedCount <= 0) return
        val ids =
            ChatReadGate.idsToMarkRead(
                count = boundedCount,
                idAt = { list[it].id },
                isOutboundAt = { list[it].isOutbound },
                alreadyMarkedUpTo = readMarkWatermark,
            )
        if (ids.isEmpty()) return
        telegramManager().markMessagesAsRead(chatId, ids, forumTopicId = forumTopicId)
        val newest = ids.max()
        if (newest > readMarkWatermark) readMarkWatermark = newest
    }
}
