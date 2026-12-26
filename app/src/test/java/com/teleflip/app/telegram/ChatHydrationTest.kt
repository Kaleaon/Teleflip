// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ChatHydrationTest {
    private fun tdChat(
        chatId: Long,
        chatTitle: String,
    ): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            title = chatTitle
        }

    @Test
    fun hydrateChats_deduplicatesAndShortCircuitsCachedEntries() =
        runTest {
            val fetchedIds = mutableListOf<Long>()
            val cached = mapOf(1L to tdChat(1L, "Cached Chat"))

            val result =
                ChatHydration.hydrateChats(
                    chatIds = listOf(1L, 2L, 1L, 3L, 2L),
                    cachedChat = { cached[it] },
                ) { chatId ->
                    fetchedIds.add(chatId)
                    tdChat(chatId, "Remote $chatId")
                }

            assertEquals(listOf(2L, 3L), fetchedIds)
            assertEquals("Cached Chat", result[1L]?.title)
            assertEquals("Remote 2", result[2L]?.title)
            assertEquals("Remote 3", result[3L]?.title)
        }

    @Test
    fun hydrateChats_capsConcurrencyAcross100UncachedIds() =
        runTest(UnconfinedTestDispatcher()) {
            val pending = ArrayDeque<Pair<Long, CompletableDeferred<TdApi.Chat?>>>()
            val inFlight = AtomicInteger(0)
            var peakInFlight = 0
            val ids = (1L..100L).toList()

            val job =
                async {
                    ChatHydration.hydrateChats(
                        chatIds = ids,
                        maxConcurrency = ChatHydration.DEFAULT_MAX_CONCURRENCY,
                    ) { chatId ->
                        val current = inFlight.incrementAndGet()
                        if (current > peakInFlight) peakInFlight = current
                        val deferred = CompletableDeferred<TdApi.Chat?>()
                        pending.addLast(chatId to deferred)
                        try {
                            deferred.await()
                        } finally {
                            inFlight.decrementAndGet()
                        }
                    }
                }

            assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, pending.size)
            while (pending.isNotEmpty()) {
                val (chatId, deferred) = pending.removeFirst()
                deferred.complete(tdChat(chatId, "Chat $chatId"))
                assertTrue(
                    "In-flight RPCs must not exceed ${ChatHydration.DEFAULT_MAX_CONCURRENCY}",
                    inFlight.get() <= ChatHydration.DEFAULT_MAX_CONCURRENCY,
                )
            }

            val result = job.await()
            assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, peakInFlight)
            assertEquals(100, result.size)
            assertEquals("Chat 100", result[100L]?.title)
        }

    @Test
    fun hydrateChats_handlesPartialErrorsAndExceptionsWithoutAbortingBatch() =
        runTest {
            val result =
                ChatHydration.hydrateChats(
                    chatIds = listOf(10L, 20L, 30L, 40L),
                    maxConcurrency = 2,
                ) { chatId ->
                    when (chatId) {
                        20L -> null
                        30L -> throw IllegalStateException("Simulated RPC failure")
                        else -> tdChat(chatId, "OK $chatId")
                    }
                }

            assertEquals(2, result.size)
            assertEquals("OK 10", result[10L]?.title)
            assertFalse(result.containsKey(20L))
            assertFalse(result.containsKey(30L))
            assertEquals("OK 40", result[40L]?.title)
        }

    @Test
    fun hydrateChats_stopsQueuedDispatchesImmediatelyOnCancellation() =
        runTest(UnconfinedTestDispatcher()) {
            val dispatched = mutableListOf<Long>()
            val pending = ArrayDeque<CompletableDeferred<TdApi.Chat?>>()
            val ids = (1L..100L).toList()

            val job =
                launch {
                    ChatHydration.hydrateChats(
                        chatIds = ids,
                        maxConcurrency = ChatHydration.DEFAULT_MAX_CONCURRENCY,
                    ) { chatId ->
                        dispatched.add(chatId)
                        val deferred = CompletableDeferred<TdApi.Chat?>()
                        pending.addLast(deferred)
                        deferred.await()
                    }
                }

            assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, dispatched.size)
            job.cancel("Menu closed")
            while (pending.isNotEmpty()) {
                pending.removeFirst().complete(tdChat(999L, "Late"))
            }

            assertEquals(
                "No further queued IDs should be dispatched after cancellation",
                ChatHydration.DEFAULT_MAX_CONCURRENCY,
                dispatched.size,
            )
        }

    @Test
    fun hydrateChatTitles_trimsTitlesAndSkipsBlankResults() =
        runTest {
            val result =
                ChatHydration.hydrateChatTitles(
                    chatIds = listOf(1L, 2L, 3L),
                    cachedTitle = { if (it == 1L) "  Cached Title  " else null },
                ) { chatId ->
                    when (chatId) {
                        2L -> tdChat(2L, "   ")
                        else -> tdChat(chatId, "  Fetched $chatId  ")
                    }
                }

            assertEquals(mapOf(1L to "Cached Title", 3L to "Fetched 3"), result)
        }
}
