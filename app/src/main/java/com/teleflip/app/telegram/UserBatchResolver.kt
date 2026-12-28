// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.drinkless.tdlib.TdApi

/**
 * Shared cache-first, deduplicating, bounded-concurrency [TdApi.User] batch resolver.
 *
 * Reads [userCache] before launching any coroutines, deduplicates requested user IDs,
 * fetches only cache misses concurrently with a [Semaphore] capped at [maxConcurrency],
 * stores fetched users back into [userCache], and returns a [Map] keyed by user ID so
 * callers can map their original collections in exact order.
 */
object UserBatchResolver {
    const val DEFAULT_MAX_CONCURRENCY = TelegramManager.DEFAULT_CHAT_BATCH_SIZE

    suspend fun resolveUsers(
        userIds: Iterable<Long>,
        userCache: BoundedCache<Long, TdApi.User>,
        sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
        maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
        ignoreErrors: Boolean = false,
    ): Map<Long, TdApi.User> {
        val uniqueIds = LinkedHashSet<Long>()
        for (userId in userIds) {
            uniqueIds.add(userId)
        }
        if (uniqueIds.isEmpty()) return emptyMap()

        val resolved = LinkedHashMap<Long, TdApi.User>(uniqueIds.size)
        val missingIds = ArrayList<Long>()
        for (userId in uniqueIds) {
            val cached = userCache[userId]
            if (cached != null) {
                resolved[userId] = cached
            } else {
                missingIds.add(userId)
            }
        }

        if (missingIds.isNotEmpty()) {
            val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
            val fetched =
                coroutineScope {
                    missingIds.map { userId ->
                        async {
                            semaphore.withPermit {
                                fetchSingleUser(userId, userCache, sendQuery, ignoreErrors)
                            }
                        }
                    }.awaitAll()
                }
            for ((userId, user) in fetched) {
                if (user != null) {
                    resolved[userId] = user
                }
            }
        }
        return resolved
    }

    private suspend fun fetchSingleUser(
        userId: Long,
        userCache: BoundedCache<Long, TdApi.User>,
        sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
        ignoreErrors: Boolean,
    ): Pair<Long, TdApi.User?> {
        val cached = userCache[userId]
        if (cached != null) return userId to cached
        val user =
            try {
                val result = sendQuery(TdApi.GetUser(userId))
                if (ignoreErrors) result as? TdApi.User else result as TdApi.User
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ignoreErrors) null else throw e
            }
        if (user != null) {
            userCache[userId] = user
        }
        return userId to user
    }
}
