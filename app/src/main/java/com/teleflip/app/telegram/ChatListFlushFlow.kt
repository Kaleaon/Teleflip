package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Coalesced chat-list publication and ordering: mutations mark
 * the list dirty, one flush per 120 ms window folds pending
 * chats into the map, sorts pinned/order/date and emits once.
 * Extracted verbatim from TelegramManager (CODE-01 slice 120);
 * TelegramManager keeps delegating stubs with the original
 * signatures. Scope, chat maps and the chats StateFlow stay
 * owned by the manager and arrive by reference; flush state
 * and the batch job move with the cluster.
 */
class ChatListFlushFlow(
    private val scope: CoroutineScope,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val chats: MutableStateFlow<List<ChatModel>>,
) {
    private var chatListFlushRequested = false
    private var batchJob: Job? = null
    private val chatListFlushLock = Any()

    /**
     * Coalesced chat-list publication (Joe-reported 1.1.6
     * startup, Dec 12 2026). addOrUpdateChat already batched at
     * 120 ms, but updateChatLastMessage / updateChatPosition /
     * updateUserCache each did a full sort + full list copy +
     * StateFlow emission per TDLib update — hundreds of them
     * during initial sync, each one re-filtering and
     * re-submitting the whole list on the main thread. That is
     * the 15-30 s hang and a steady allocation stream against
     * the 48 MiB heap. Every mutation now just marks the list
     * dirty; one flush per 120 ms window sorts and emits once.
     */
    fun scheduleChatListFlush() {
        synchronized(chatListFlushLock) {
            chatListFlushRequested = true
            if (batchJob?.isActive == true) return
            batchJob =
                scope.launch {
                    while (true) {
                        delay(120)
                        val updates: List<ChatModel>
                        synchronized(pendingChats) {
                            updates = pendingChats.values.toList()
                            pendingChats.clear()
                        }
                        // Exit only under the same lock schedule
                        // takes, so a mutation landing as the loop
                        // idles out can never be lost.
                        val idle =
                            synchronized(chatListFlushLock) {
                                if (updates.isEmpty() && !chatListFlushRequested) {
                                    batchJob = null
                                    true
                                } else {
                                    chatListFlushRequested = false
                                    false
                                }
                            }
                        if (idle) return@launch
                        synchronized(chatMap) {
                            for (model in updates) {
                                chatMap[model.id] = model
                            }
                            val sortedList = sortChatList(chatMap.values.toList())
                            chatMap.clear()
                            sortedList.forEach { chatMap[it.id] = it }
                        }
                        chats.value = synchronized(chatMap) { chatMap.values.toList() }
                    }
                }
        }
    }

    /**
     * Sorts chats like official Telegram clients: pinned first, then by TDLib
     * list order, falling back to the last message date (newest at top).
     */
    fun sortChatList(chats: List<ChatModel>): List<ChatModel> =
        chats.sortedWith(
            compareByDescending<ChatModel> { it.isPinned }
                .thenByDescending { it.order }
                .thenByDescending { it.lastMessageDate }
                .thenByDescending { it.lastMessageId },
        )
}
