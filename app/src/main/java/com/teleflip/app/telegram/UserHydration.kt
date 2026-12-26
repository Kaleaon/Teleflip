// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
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
 * Cache-first, bounded-concurrency [TdApi.User] hydration shared by
 * contact and blocked-user loaders. Reads [BoundedCache] before issuing
 * `TdApi.GetUser` RPCs, caps in-flight fetches with a fixed worker pool,
 * writes resolved users back into the cache, and accumulates results in
 * a thread-safe map.
 */
object UserHydration {
    const val DEFAULT_MAX_CONCURRENCY = 6

    suspend fun hydrateUsers(
        userIds: List<Long>,
        userCache: BoundedCache<Long, TdApi.User>,
        maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
        fetchUser: suspend (Long) -> TdApi.User?,
    ): List<TdApi.User> {
        if (userIds.isEmpty()) return emptyList()
        val seenIds = LinkedHashSet<Long>(userIds.size)
        val results = ConcurrentHashMap<Long, TdApi.User>()
        val missingIds = ArrayList<Long>()
        for (uid in userIds) {
            if (!seenIds.add(uid)) continue
            val cached = userCache[uid]
            if (cached != null) {
                results[uid] = cached
            } else {
                missingIds.add(uid)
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
                            val uid = missingIds[idx]
                            val user =
                                userCache[uid]
                                    ?: safeFetchUser(uid, fetchUser)?.also { userCache[it.id] = it }
                            if (user != null) {
                                results[uid] = user
                            }
                        }
                    }
                }
            }
        }
        return seenIds.mapNotNull { results[it] }
    }

    private suspend fun safeFetchUser(
        userId: Long,
        fetchUser: suspend (Long) -> TdApi.User?,
    ): TdApi.User? =
        try {
            fetchUser(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    suspend fun fetchUser(
        client: Client,
        userId: Long,
    ): TdApi.User? =
        suspendCancellableCoroutine { continuation ->
            try {
                client.send(TdApi.GetUser(userId)) { uObj ->
                    if (continuation.isActive) {
                        continuation.resume(uObj as? TdApi.User)
                    }
                }
            } catch (_: Exception) {
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            }
        }
}
