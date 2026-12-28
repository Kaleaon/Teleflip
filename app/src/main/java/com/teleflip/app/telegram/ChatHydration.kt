// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Cache-first, bounded-concurrency [TdApi.Chat] hydration shared by
 * notification exception and UI menu loaders. Deduplicates chat IDs in
 * encounter order, checks in-memory chat state before issuing `TdApi.GetChat`
 * RPCs, caps in-flight fetches with a fixed worker pool, and accumulates
 * results in a thread-safe map.
 */
object ChatHydration {
    const val DEFAULT_MAX_CONCURRENCY = 6

    suspend fun hydrateChats(
        chatIds: Collection<Long>,
        cachedChat: (Long) -> TdApi.Chat? = { null },
        maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
        fetchChat: suspend (Long) -> TdApi.Chat?,
    ): Map<Long, TdApi.Chat> {
        if (chatIds.isEmpty()) return emptyMap()
        val seenIds = LinkedHashSet<Long>(chatIds.size)
        val results = ConcurrentHashMap<Long, TdApi.Chat>()
        val missingIds = ArrayList<Long>()
        for (chatId in chatIds) {
            if (!seenIds.add(chatId)) continue
            val cached = cachedChat(chatId)
            if (cached != null) {
                results[chatId] = cached
            } else {
                missingIds.add(chatId)
            }
        }
        if (missingIds.isNotEmpty()) {
            val workerCount = minOf(maxConcurrency.coerceAtLeast(1), missingIds.size)
            val nextIndex = AtomicInteger(0)
            coroutineScope {
                repeat(workerCount) {
                    launch {
                        while (isActive) {
                            val idx = nextIndex.getAndIncrement()
                            if (idx >= missingIds.size) break
                            val chatId = missingIds[idx]
                            val chat = cachedChat(chatId) ?: safeFetchChat(chatId, fetchChat)
                            if (chat != null) {
                                results[chatId] = chat
                            }
                        }
                    }
                }
            }
        }
        return results
    }

    suspend fun hydrateChatTitles(
        chatIds: Collection<Long>,
        cachedTitle: (Long) -> String? = { null },
        maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
        fetchChat: suspend (Long) -> TdApi.Chat?,
    ): Map<Long, String> {
        if (chatIds.isEmpty()) return emptyMap()
        val seenIds = LinkedHashSet<Long>(chatIds.size)
        val titles = ConcurrentHashMap<Long, String>()
        val missingIds = ArrayList<Long>()
        for (chatId in chatIds) {
            if (!seenIds.add(chatId)) continue
            val cached = cachedTitle(chatId)?.trim().orEmpty()
            if (cached.isNotEmpty()) {
                titles[chatId] = cached
            } else {
                missingIds.add(chatId)
            }
        }
        if (missingIds.isNotEmpty()) {
            val fetched =
                hydrateChats(
                    chatIds = missingIds,
                    maxConcurrency = maxConcurrency,
                    fetchChat = fetchChat,
                )
            for ((chatId, chat) in fetched) {
                val title = chat.title?.trim().orEmpty()
                if (title.isNotEmpty()) {
                    titles[chatId] = title
                }
            }
        }
        return titles
    }

    fun cachedChatTitleLookup(manager: TelegramManager): (Long) -> String? {
        var snapshotById: Map<Long, ChatModel>? = null
        return { chatId ->
            val direct = manager.cachedChat(chatId)?.title?.trim().orEmpty()
            if (direct.isNotEmpty()) {
                direct
            } else {
                val map =
                    snapshotById
                        ?: manager.chats.value.associateBy { it.id }.also { snapshotById = it }
                map[chatId]?.title?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
    }

    suspend fun fetchChat(
        client: Client,
        chatId: Long,
    ): TdApi.Chat? =
        suspendCancellableCoroutine { continuation ->
            try {
                client.send(TdApi.GetChat(chatId)) { obj ->
                    if (continuation.isActive) {
                        continuation.resume(obj as? TdApi.Chat)
                    }
                }
            } catch (_: Exception) {
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            }
        }

    suspend fun fetchChat(
        features: TelegramFeatures,
        chatId: Long,
    ): TdApi.Chat? =
        suspendCancellableCoroutine { continuation ->
            try {
                features.chat(chatId) { result ->
                    if (continuation.isActive) {
                        continuation.resume(result.getOrNull())
                    }
                }
            } catch (_: Exception) {
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            }
        }

    private suspend fun safeFetchChat(
        chatId: Long,
        fetchChat: suspend (Long) -> TdApi.Chat?,
    ): TdApi.Chat? =
        try {
            fetchChat(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}
