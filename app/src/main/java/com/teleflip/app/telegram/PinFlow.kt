package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Chat-pin and message-pin toggling with optimistic local state
 * and rollback on server refusal, extracted verbatim from
 * TelegramManager (CODE-01 slice 95). TelegramManager keeps
 * delegating stubs; the scope, TDLib client provider, chat map
 * (by reference, so synchronized blocks guard the same object),
 * chat/message state flows, chat-list sorter, and
 * operation-error reporting arrive as seams so behaviour is
 * unchanged.
 */
class PinFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val sortChatList: (List<ChatModel>) -> List<ChatModel>,
    private val reportOperationError: (String) -> Unit,
) {
    fun toggleChatPin(
        chatId: Long,
        currentPinned: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newValue = !currentPinned
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(isPinned = newValue)
            }
            val sortedList = sortChatList(chatMap.values.toList())
            chatMap.clear()
            sortedList.forEach { chatMap[it.id] = it }
        }
        chats.value = synchronized(chatMap) { chatMap.values.toList() }

        val client = tdClient()
        if (client == null) {
            onResult?.invoke(newValue)
            return
        }

        val request =
            TdApi.ToggleChatIsPinned().apply {
                this.chatList = TdApi.ChatListMain()
                this.chatId = chatId
                this.isPinned = newValue
            }
        client.send(request) { result ->
            if (result is TdApi.Error) {
                reportOperationError(result.message)
                synchronized(chatMap) {
                    val existing = chatMap[chatId]
                    if (existing != null) {
                        chatMap[chatId] = existing.copy(isPinned = currentPinned)
                    }
                    val sortedList = sortChatList(chatMap.values.toList())
                    chatMap.clear()
                    sortedList.forEach { chatMap[it.id] = it }
                }
                chats.value = synchronized(chatMap) { chatMap.values.toList() }
            }
            scope.launch(Dispatchers.Main) { onResult?.invoke(if (result is TdApi.Ok) newValue else currentPinned) }
        }
    }

    private fun updateLocalPinnedState(
        chatId: Long,
        messageId: Long,
        newPinned: Boolean,
    ) {
        messages.update { current ->
            val chatMsgs =
                (current[chatId] ?: emptyList()).map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(isPinned = newPinned)
                    } else {
                        msg
                    }
                }
            current + (chatId to chatMsgs)
        }

        synchronized(chatMap) {
            val existing = chatMap[chatId] ?: chats.value.find { it.id == chatId }
            if (existing != null) {
                val currentPinnedIds = existing.getEffectivePinnedMessageIds()
                val newPinnedIds =
                    if (newPinned) {
                        if (currentPinnedIds.contains(messageId)) currentPinnedIds else currentPinnedIds + messageId
                    } else {
                        currentPinnedIds.filter { it != messageId }
                    }
                val newPinnedSingleId = newPinnedIds.lastOrNull() ?: 0L
                chatMap[chatId] =
                    existing.copy(
                        pinnedMessageId = newPinnedSingleId,
                        pinnedMessageIds = newPinnedIds,
                    )
            }
        }
        chats.value =
            synchronized(chatMap) {
                if (chatMap.isNotEmpty()) {
                    chatMap.values.toList()
                } else {
                    chats.value.map { chat ->
                        if (chat.id == chatId) {
                            val currentPinnedIds = chat.getEffectivePinnedMessageIds()
                            val newPinnedIds =
                                if (newPinned) {
                                    if (currentPinnedIds.contains(messageId)) currentPinnedIds else currentPinnedIds + messageId
                                } else {
                                    currentPinnedIds.filter { it != messageId }
                                }
                            val newPinnedSingleId = newPinnedIds.lastOrNull() ?: 0L
                            chat.copy(
                                pinnedMessageId = newPinnedSingleId,
                                pinnedMessageIds = newPinnedIds,
                            )
                        } else {
                            chat
                        }
                    }
                }
            }
    }

    fun togglePinMessage(
        chatId: Long,
        messageId: Long,
        currentPinned: Boolean,
        disableNotification: Boolean = false,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newPinned = !currentPinned
        updateLocalPinnedState(chatId, messageId, newPinned)

        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            onResult?.invoke(newPinned)
            return
        }
        val request =
            if (newPinned) {
                TdApi.PinChatMessage().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.disableNotification = disableNotification
                }
            } else {
                TdApi.UnpinChatMessage(chatId, messageId)
            }
        client.send(request) { result ->
            if (result is TdApi.Ok) {
                updateLocalPinnedState(chatId, messageId, newPinned)
            } else if (result is TdApi.Error) {
                reportOperationError(result.message)
                // The server refused the pin change: roll the optimistic
                // local state back, so the UI never shows a pin the
                // server does not have (same rule toggleChatPin
                // already applies to chat pins).
                updateLocalPinnedState(chatId, messageId, currentPinned)
            }
            if (onResult != null) {
                try {
                    scope.launch(Dispatchers.Main) { onResult.invoke(if (result is TdApi.Ok) newPinned else currentPinned) }
                } catch (e: Throwable) {
                    onResult.invoke(if (result is TdApi.Ok) newPinned else currentPinned)
                }
            }
        }
    }
}
