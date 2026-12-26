// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class UserBatchResolverTest {
    private fun tdUser(
        id: Long,
        firstName: String = "User$id",
    ): TdApi.User =
        TdApi.User().apply {
            this.id = id
            this.firstName = firstName
            this.lastName = ""
            this.status = TdApi.UserStatusOffline()
        }

    @Test
    fun resolveUsers_returnsEmptyWithoutQueryingForEmptyInput() =
        runTest {
            var calls = 0
            val cache = BoundedCache<Long, TdApi.User>(64)

            val result =
                UserBatchResolver.resolveUsers(
                    userIds = emptyList(),
                    userCache = cache,
                    sendQuery = {
                        calls++
                        error("Should not query")
                    },
                )

            assertTrue(result.isEmpty())
            assertEquals(0, calls)
        }

    @Test
    fun resolveUsers_returnsCachedUsersWithoutIssuingRpc() =
        runTest {
            var calls = 0
            val cache = BoundedCache<Long, TdApi.User>(64)
            cache[1L] = tdUser(1L, "Alice")
            cache[2L] = tdUser(2L, "Bob")

            val result =
                UserBatchResolver.resolveUsers(
                    userIds = listOf(1L, 2L, 1L),
                    userCache = cache,
                    sendQuery = {
                        calls++
                        error("Should not query")
                    },
                )

            assertEquals(0, calls)
            assertEquals(2, result.size)
            assertEquals("Alice", result[1L]?.firstName)
            assertEquals("Bob", result[2L]?.firstName)
        }

    @Test
    fun resolveUsers_deduplicatesAndRespectsBoundedConcurrency() =
        runTest {
            val cache = BoundedCache<Long, TdApi.User>(512)
            val inFlight = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)
            val totalCalls = AtomicInteger(0)

            val ids = (1L..50L).toList() + (1L..50L).toList()
            val result =
                UserBatchResolver.resolveUsers(
                    userIds = ids,
                    userCache = cache,
                    maxConcurrency = 10,
                    sendQuery = { fn ->
                        val req = fn as TdApi.GetUser
                        totalCalls.incrementAndGet()
                        val current = inFlight.incrementAndGet()
                        peakConcurrency.accumulateAndGet(current, ::maxOf)
                        try {
                            delay(50L)
                            tdUser(req.userId)
                        } finally {
                            inFlight.decrementAndGet()
                        }
                    },
                )

            assertEquals(50, totalCalls.get())
            assertEquals(50, result.size)
            assertEquals(250L, currentTime)
            assertTrue("Expected concurrent execution, peak=${peakConcurrency.get()}", peakConcurrency.get() > 1)
            assertTrue("Expected peak <= 10, peak=${peakConcurrency.get()}", peakConcurrency.get() <= 10)
            assertEquals("User50", cache[50L]?.firstName)
        }

    @Test
    fun resolveUsers_propagatesErrorsInStrictMode() =
        runTest {
            val cache = BoundedCache<Long, TdApi.User>(64)

            try {
                UserBatchResolver.resolveUsers(
                    userIds = listOf(1L, 2L, 3L),
                    userCache = cache,
                    ignoreErrors = false,
                    sendQuery = { fn ->
                        val req = fn as TdApi.GetUser
                        if (req.userId == 2L) error("TDLib error for user 2")
                        tdUser(req.userId)
                    },
                )
                fail("Expected exception in strict mode")
            } catch (e: IllegalStateException) {
                assertEquals("TDLib error for user 2", e.message)
            }
        }

    @Test
    fun resolveUsers_skipsFailedIdsInBestEffortMode() =
        runTest {
            val cache = BoundedCache<Long, TdApi.User>(64)

            val result =
                UserBatchResolver.resolveUsers(
                    userIds = listOf(1L, 2L, 3L),
                    userCache = cache,
                    ignoreErrors = true,
                    sendQuery = { fn ->
                        val req = fn as TdApi.GetUser
                        if (req.userId == 2L) error("Missing user 2")
                        tdUser(req.userId)
                    },
                )

            assertEquals(2, result.size)
            assertEquals("User1", result[1L]?.firstName)
            assertFalse(result.containsKey(2L))
            assertEquals("User3", result[3L]?.firstName)
        }

    @Test
    fun resolveUsers_rethrowsCancellationExceptionEvenWhenIgnoringErrors() =
        runTest {
            val cache = BoundedCache<Long, TdApi.User>(64)

            try {
                UserBatchResolver.resolveUsers(
                    userIds = listOf(1L, 2L),
                    userCache = cache,
                    ignoreErrors = true,
                    sendQuery = {
                        throw CancellationException("Dialog cancelled")
                    },
                )
                fail("Expected CancellationException to propagate")
            } catch (e: CancellationException) {
                assertEquals("Dialog cancelled", e.message)
            }
        }
}
