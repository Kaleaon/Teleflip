package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Chat-action (typing / recording / uploading) handling extracted
 * verbatim from TelegramManager (CODE-01 slice 70): throttled
 * outgoing SendChatAction, incoming UpdateChatAction tracking with
 * one 6-second expiry Job per chat, per-topic filtering, and label
 * publishing into the chat list. TelegramManager keeps delegating
 * stubs for every entry point; the coroutine scope, chat map, user
 * cache, current-user lookup, TDLib send funnel, and chat-list
 * publish arrive as seams so behaviour is unchanged.
 */
class ChatActionFlow(
    private val scope: CoroutineScope,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val currentUserId: () -> Long?,
    private val sendRequest: (TdApi.Function<*>) -> Unit,
    private val publishChatList: () -> Unit,
) {
    private val tag = "TelegramManager"

    // Live per-chat peer activity ("typing…", "Alice is recording voice…")
    // driven by UpdateChatAction with one 6-second expiry Job per chat.
    private val _chatActions = MutableStateFlow<Map<Long, String>>(emptyMap())
    val chatActions: StateFlow<Map<Long, String>> = _chatActions.asStateFlow()
    private val chatActionsLock = Any()
    private val activeChatActionEntries = HashMap<Long, LinkedHashMap<String, ActivePeerAction>>()
    private val chatActionExpiryJobs = ConcurrentHashMap<Long, Job>()
    private val lastSentChatAction = ConcurrentHashMap<Long, Pair<Int, Long>>()
    internal var chatActionExpiryMs: Long = 6_000L
    internal var chatActionThrottleMs: Long = 5_000L
    internal var chatActionClockMs: () -> Long = { System.currentTimeMillis() }

    // =========================================================================
    // Telegram API ToS §1.4 Compliance: Typing indicator & chat actions
    // Typing/recording/upload statuses must be sent and displayed correctly
    // =========================================================================
    fun sendChatAction(
        chatId: Long,
        action: TdApi.ChatAction,
        messageThreadId: Long = 0L,
    ) {
        try {
            val now = chatActionClockMs()
            if (action is TdApi.ChatActionCancel) {
                lastSentChatAction.remove(chatId)
            } else {
                val previous = lastSentChatAction[chatId]
                if (previous != null && previous.first == action.constructor && (now - previous.second) < chatActionThrottleMs) {
                    return
                }
                lastSentChatAction[chatId] = action.constructor to now
            }
            val chat = chatMap[chatId]
            val resolvedThreadId = if (messageThreadId != 0L) messageThreadId else (chat?.activeTopicId ?: 0L)
            val req =
                TdApi.SendChatAction().apply {
                    this.chatId = chatId
                    if (resolvedThreadId != 0L) {
                        this.topicId = messageTopicFor(chat, resolvedThreadId)
                    }
                    this.action = action
                }
            sendRequest(req)
        } catch (e: Exception) {
            Log.w(tag, "sendChatAction failed: ${e.message}")
        }
    }

    fun sendTypingAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ) {
        sendChatAction(chatId, TdApi.ChatActionTyping(), messageThreadId)
    }

    fun cancelTypingAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ) {
        sendChatAction(chatId, TdApi.ChatActionCancel(), messageThreadId)
    }

    fun getActiveChatAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ): String {
        val entries =
            synchronized(chatActionsLock) {
                activeChatActionEntries[chatId]?.values?.toList().orEmpty()
            }
        if (entries.isEmpty()) return ""
        val filtered = filterActionsForTopic(entries, messageThreadId)
        val isGroup = chatMap[chatId]?.chatType == ChatType.GROUP
        return formatActiveChatActions(filtered, isGroup)
    }

    internal fun handleChatActionUpdate(update: TdApi.UpdateChatAction) {
        val sender = update.senderId
        val myUserId = currentUserId()
        if (sender is TdApi.MessageSenderUser && myUserId != null && sender.userId == myUserId) {
            return
        }
        val senderKey = chatActionSenderKey(sender) ?: return
        val label = formatChatActionLabel(update.action)
        val newChatLabel: String
        synchronized(chatActionsLock) {
            if (label == null) {
                val perChat = activeChatActionEntries[update.chatId]
                perChat?.remove(senderKey)
                if (perChat != null && perChat.isEmpty()) {
                    activeChatActionEntries.remove(update.chatId)
                }
            } else {
                val perChat = activeChatActionEntries.getOrPut(update.chatId) { LinkedHashMap() }
                val entry =
                    ActivePeerAction(
                        senderKey = senderKey,
                        senderName = resolveChatActionSenderName(sender),
                        label = label,
                        messageThreadId = chatActionTopicThreadId(update.topicId),
                        expiresAtMillis = chatActionClockMs() + chatActionExpiryMs,
                    )
                perChat.remove(senderKey)
                perChat[senderKey] = entry
            }
            newChatLabel = recomputeChatActionLocked(update.chatId)
            scheduleChatActionExpiryLocked(update.chatId)
        }
        publishChatActionLabel(update.chatId, newChatLabel)
    }

    internal fun clearChatActionForSender(
        chatId: Long,
        sender: TdApi.MessageSender?,
    ) {
        val senderKey = chatActionSenderKey(sender) ?: return
        val newChatLabel: String
        var changed = false
        synchronized(chatActionsLock) {
            val perChat = activeChatActionEntries[chatId] ?: return
            if (perChat.remove(senderKey) != null) {
                changed = true
                if (perChat.isEmpty()) {
                    activeChatActionEntries.remove(chatId)
                }
                newChatLabel = recomputeChatActionLocked(chatId)
                scheduleChatActionExpiryLocked(chatId)
            } else {
                newChatLabel = ""
            }
        }
        if (changed) {
            publishChatActionLabel(chatId, newChatLabel)
        }
    }

    internal fun clearAllChatActions() {
        synchronized(chatActionsLock) {
            chatActionExpiryJobs.values.forEach { it.cancel() }
            chatActionExpiryJobs.clear()
            activeChatActionEntries.clear()
            lastSentChatAction.clear()
        }
        _chatActions.value = emptyMap()
    }

    private fun resolveChatActionSenderName(sender: TdApi.MessageSender?): String =
        when (sender) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                val name = user?.firstName?.trim().orEmpty()
                name.ifBlank { user?.lastName?.trim().orEmpty() }
            }
            is TdApi.MessageSenderChat -> chatMap[sender.chatId]?.title?.trim().orEmpty()
            else -> ""
        }

    private fun recomputeChatActionLocked(chatId: Long): String {
        val entries = activeChatActionEntries[chatId]?.values.orEmpty()
        if (entries.isEmpty()) return ""
        val isGroup = chatMap[chatId]?.chatType == ChatType.GROUP
        return formatActiveChatActions(entries, isGroup)
    }

    private fun scheduleChatActionExpiryLocked(chatId: Long) {
        chatActionExpiryJobs.remove(chatId)?.cancel()
        val nextExpiry = activeChatActionEntries[chatId]?.values?.minOfOrNull { it.expiresAtMillis } ?: return
        val delayMs = (nextExpiry - chatActionClockMs()).coerceAtLeast(1L)
        chatActionExpiryJobs[chatId] =
            scope.launch {
                delay(delayMs)
                pruneExpiredChatActions(chatId)
            }
    }

    private fun pruneExpiredChatActions(chatId: Long) {
        val now = chatActionClockMs()
        val newChatLabel: String
        synchronized(chatActionsLock) {
            val perChat = activeChatActionEntries[chatId] ?: return
            val iterator = perChat.values.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().expiresAtMillis <= now) {
                    iterator.remove()
                }
            }
            if (perChat.isEmpty()) {
                activeChatActionEntries.remove(chatId)
            }
            newChatLabel = recomputeChatActionLocked(chatId)
            scheduleChatActionExpiryLocked(chatId)
        }
        publishChatActionLabel(chatId, newChatLabel)
    }

    private fun publishChatActionLabel(
        chatId: Long,
        label: String,
    ) {
        val currentMap = _chatActions.value
        val previous = currentMap[chatId].orEmpty()
        if (previous != label) {
            val updated = currentMap.toMutableMap()
            if (label.isEmpty()) {
                updated.remove(chatId)
            } else {
                updated[chatId] = label
            }
            _chatActions.value = updated
        }
        var chatListChanged = false
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null && existing.activeChatAction != label) {
                chatMap[chatId] = existing.copy(activeChatAction = label)
                chatListChanged = true
            }
        }
        if (chatListChanged) {
            publishChatList()
        }
    }
}
