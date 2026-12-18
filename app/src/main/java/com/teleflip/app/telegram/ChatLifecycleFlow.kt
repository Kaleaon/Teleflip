package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Chat open/close lifecycle (Telegram API ToS 1.4) plus the
 * live-message retention trimming that runs on close and on
 * memory trim. Extracted verbatim from TelegramManager
 * (CODE-01 slice 112); TelegramManager keeps delegating stubs
 * with the original signatures. The open-chat id, message
 * state, recency order and chat map stay in TelegramManager
 * and arrive as provider/setter/shared-state seams.
 */
@Suppress("LongParameterList")
class ChatLifecycleFlow(
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val recentMessageChatOrder: LinkedHashSet<Long>,
    private val openChatId: () -> Long,
    private val setOpenChatId: (Long) -> Unit,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val markChatUnread: (Long, Boolean, (Result<TdApi.Ok>) -> Unit) -> Unit,
    private val cancelTypingAction: (Long) -> Unit,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val retainSavedFingerprints: (Set<Long>) -> Unit,
    private val onChatOpened: (Long) -> Unit = {},
    private val replaceIndexedMessages: (Map<Long, List<MessageModel>>) -> Unit = {},
    private val compactIndexedMessagesIfNeeded: (Map<Long, List<MessageModel>>) -> Unit = {},
) {
    // =========================================================================
    // Telegram API ToS §1.4 Compliance: Chat open/close lifecycle
    // Required so that last-seen/online statuses are reported correctly
    // =========================================================================
    fun touchMessageChat(chatId: Long) {
        synchronized(recentMessageChatOrder) {
            recentMessageChatOrder.remove(chatId)
            recentMessageChatOrder.add(chatId)
        }
    }

    fun applyLiveMessageRetention(
        current: Map<Long, List<MessageModel>>,
        chatId: Long,
        updatedMessages: List<MessageModel>,
        anchor: LiveMessageRetentionPolicy.TrimAnchor = LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
    ): Map<Long, List<MessageModel>> {
        val trimmed =
            LiveMessageRetentionPolicy.trimMessages(
                messages = updatedMessages,
                isActiveChat = chatId == openChatId(),
                anchor = anchor,
            )
        val recentOrder =
            synchronized(recentMessageChatOrder) {
                recentMessageChatOrder.remove(chatId)
                recentMessageChatOrder.add(chatId)
                recentMessageChatOrder.toList()
            }
        val unchanged =
            current.containsKey(chatId) &&
                current[chatId] == trimmed &&
                current.size <= LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS
        if (unchanged) return current

        val withUpdated = current + (chatId to trimmed)
        val bounded =
            LiveMessageRetentionPolicy.enforceChatLimit(
                messagesByChat = withUpdated,
                recentChatOrder = recentOrder,
                pinnedChatId = openChatId(),
            )
        if (bounded.size < withUpdated.size) {
            synchronized(recentMessageChatOrder) {
                recentMessageChatOrder.retainAll(bounded.keys)
            }
            retainSavedFingerprints(bounded.keys)
            replaceIndexedMessages(bounded)
        } else {
            compactIndexedMessagesIfNeeded(bounded)
        }
        return bounded
    }

    fun openChat(chatId: Long) {
        setOpenChatId(chatId)
        touchMessageChat(chatId)
        if (synchronized(chatMap) { chatMap[chatId]?.isMarkedUnread == true }) markChatUnread(chatId, false) { }
        tdClient()?.send(TdApi.OpenChat(chatId), resultHandler)
        onChatOpened(chatId)
    }

    fun closeChat(chatId: Long) {
        if (openChatId() == chatId) setOpenChatId(0L)
        cancelTypingAction(chatId)
        var shouldRebuildIndex = false
        messages.update { current ->
            shouldRebuildIndex = false
            val existing = current[chatId]
            val trimmedChat =
                if (existing != null) {
                    val trimmed =
                        LiveMessageRetentionPolicy.trimMessages(
                            messages = existing,
                            isActiveChat = false,
                            anchor = LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
                        )
                    if (trimmed.size == existing.size) null else trimmed
                } else {
                    null
                }
            val updated = if (trimmedChat != null) current + (chatId to trimmedChat) else current
            val recentOrder = synchronized(recentMessageChatOrder) { recentMessageChatOrder.toList() }
            val bounded =
                LiveMessageRetentionPolicy.enforceChatLimit(
                    messagesByChat = updated,
                    recentChatOrder = recentOrder,
                    pinnedChatId = openChatId(),
                )
            val evictedChats = bounded.size < updated.size
            if (evictedChats) {
                synchronized(recentMessageChatOrder) {
                    recentMessageChatOrder.retainAll(bounded.keys)
                }
                retainSavedFingerprints(bounded.keys)
            }
            shouldRebuildIndex = trimmedChat != null || evictedChats
            bounded
        }
        if (shouldRebuildIndex) {
            replaceIndexedMessages(messages.value)
        }
        tdClient()?.send(TdApi.CloseChat(chatId), resultHandler)
    }

    fun onTrimMemory(level: Int) {
        if (!LiveMessageRetentionPolicy.shouldDropInactiveChatsOnTrim(level)) return
        messages.update { current ->
            LiveMessageRetentionPolicy.applyTrimMemory(
                messagesByChat = current,
                openChatId = openChatId(),
                level = level,
            )
        }
        val retained = messages.value
        val retainedKeys = retained.keys
        synchronized(recentMessageChatOrder) {
            recentMessageChatOrder.retainAll(retainedKeys)
        }
        retainSavedFingerprints(retainedKeys)
        replaceIndexedMessages(retained)
    }
}
