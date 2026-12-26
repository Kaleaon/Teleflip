package com.teleflip.app.telegram

import androidx.annotation.VisibleForTesting
import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coalesced chat-list publication and ordering: mutations mark
 * the list dirty, one flush per 120 ms window folds pending
 * chats into the map, sorts pinned/order/date when needed and
 * emits once. Extracted verbatim from TelegramManager
 * (CODE-01 slice 120); TelegramManager keeps delegating stubs
 * with the original signatures. Scope, chat maps and the chats
 * StateFlow stay owned by the manager and arrive by reference;
 * flush state and the batch job move with the cluster.
 */
class ChatListFlushFlow(
    private val scope: CoroutineScope,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val chats: MutableStateFlow<List<ChatModel>>,
) {
    private var chatListFlushRequested = false
    private var chatListSortRequested = false
    private var batchJob: Job? = null
    private val chatListFlushLock = Any()

    internal val sortChatListInvocations = AtomicInteger(0)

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
     * dirty; one flush per 120 ms window sorts (only when
     * ordering keys may have changed) and emits once.
     */
    fun mutateChat(
        chatId: Long,
        needsSort: Boolean = false,
        transform: (ChatModel) -> ChatModel,
    ): Boolean {
        var changed = false
        synchronized(pendingChats) {
            pendingChats[chatId]?.let { existing ->
                val updated = transform(existing)
                if (updated != existing) {
                    pendingChats[chatId] = updated
                    changed = true
                }
            }
        }
        synchronized(chatMap) {
            chatMap[chatId]?.let { existing ->
                val updated = transform(existing)
                if (updated != existing) {
                    chatMap[chatId] = updated
                    changed = true
                }
            }
        }
        if (changed) {
            scheduleChatListFlush(needsSort = needsSort)
        }
        return changed
    }

    fun mutateChats(
        chatIds: Collection<Long>,
        needsSort: Boolean = false,
        transform: (ChatModel) -> ChatModel,
    ): Boolean {
        val idSet = if (chatIds is Set<Long>) chatIds else chatIds.toSet()
        if (idSet.isEmpty()) return false
        var changed = false
        synchronized(pendingChats) {
            for (chatId in idSet) {
                pendingChats[chatId]?.let { existing ->
                    val updated = transform(existing)
                    if (updated != existing) {
                        pendingChats[chatId] = updated
                        changed = true
                    }
                }
            }
        }
        synchronized(chatMap) {
            for (chatId in idSet) {
                chatMap[chatId]?.let { existing ->
                    val updated = transform(existing)
                    if (updated != existing) {
                        chatMap[chatId] = updated
                        changed = true
                    }
                }
            }
        }
        if (changed) {
            scheduleChatListFlush(needsSort = needsSort)
        }
        return changed
    }

    fun mutateAllChats(
        needsSort: Boolean = false,
        transform: (ChatModel) -> ChatModel,
    ): Boolean {
        var changed = false
        synchronized(pendingChats) {
            for (entry in pendingChats.entries) {
                val existing = entry.value
                val updated = transform(existing)
                if (updated != existing) {
                    entry.setValue(updated)
                    changed = true
                }
            }
        }
        synchronized(chatMap) {
            for (entry in chatMap.entries) {
                val existing = entry.value
                val updated = transform(existing)
                if (updated != existing) {
                    entry.setValue(updated)
                    changed = true
                }
            }
        }
        if (changed) {
            scheduleChatListFlush(needsSort = needsSort)
        }
        return changed
    }

    fun scheduleChatListFlush(needsSort: Boolean = true) {
        synchronized(chatListFlushLock) {
            chatListFlushRequested = true
            if (needsSort) {
                chatListSortRequested = true
            }
            if (batchJob?.isActive == true) return
            batchJob =
                scope.launch {
                    while (true) {
                        delay(120)
                        if (flushPendingChatList(allowExit = true)) return@launch
                    }
                }
        }
    }

    fun flushChatListNow() {
        flushPendingChatList(allowExit = false)
    }

    @VisibleForTesting
    internal fun flushChatListNowForTesting() {
        flushPendingChatList(allowExit = false)
    }

    private fun flushPendingChatList(allowExit: Boolean): Boolean {
        val updates: List<ChatModel>
        synchronized(pendingChats) {
            updates = pendingChats.values.toList()
            pendingChats.clear()
        }
        // Exit only under the same lock schedule takes, so a mutation
        // landing as the loop idles out can never be lost.
        val shouldSort: Boolean
        val idle =
            synchronized(chatListFlushLock) {
                if (updates.isEmpty() && !chatListFlushRequested) {
                    if (allowExit) batchJob = null
                    shouldSort = false
                    true
                } else {
                    shouldSort = chatListSortRequested
                    chatListFlushRequested = false
                    chatListSortRequested = false
                    false
                }
            }
        if (idle) return true
        val snapshot =
            synchronized(chatMap) {
                for (model in updates) {
                    chatMap[model.id] = model
                }
                if (updates.isNotEmpty() || shouldSort) {
                    val sortedList = sortChatList(chatMap.values.toList())
                    chatMap.clear()
                    sortedList.forEach { chatMap[it.id] = it }
                    sortedList
                } else {
                    chatMap.values.toList()
                }
            }
        chats.value = snapshot
        return false
    }

    /**
     * Sorts chats like official Telegram clients: pinned first, then by TDLib
     * list order, falling back to the last message date (newest at top).
     */
    fun sortChatList(chats: List<ChatModel>): List<ChatModel> {
        sortChatListInvocations.incrementAndGet()
        return sortChatsPinnedFirst(chats)
    }
}
