// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ClockFormatCacheTest {
    @Test
    fun hundredConsecutiveReadsInvokeReaderOnlyOnce() {
        val readCount = AtomicInteger(0)
        val cache =
            ClockFormatCache(
                readIs24Hour = {
                    readCount.incrementAndGet()
                    false
                },
                localeProvider = { Locale.US },
            )

        repeat(100) {
            assertFalse(cache.is24Hour())
        }

        assertEquals(1, readCount.get())
    }

    @Test
    fun invalidateCausesNextReadToRequery() {
        val currentFlag = AtomicBoolean(false)
        val readCount = AtomicInteger(0)
        val cache =
            ClockFormatCache(
                readIs24Hour = {
                    readCount.incrementAndGet()
                    currentFlag.get()
                },
                localeProvider = { Locale.US },
            )

        assertFalse(cache.is24Hour())
        assertEquals(1, readCount.get())

        currentFlag.set(true)
        cache.invalidate()

        assertTrue(cache.is24Hour())
        assertEquals(2, readCount.get())
        assertTrue(cache.is24Hour())
        assertEquals(2, readCount.get())
    }

    @Test
    fun refreshImmediatelyUpdatesCachedFlag() {
        val currentFlag = AtomicBoolean(true)
        val readCount = AtomicInteger(0)
        val cache =
            ClockFormatCache(
                readIs24Hour = {
                    readCount.incrementAndGet()
                    currentFlag.get()
                },
                localeProvider = { Locale.US },
            )

        assertTrue(cache.is24Hour())
        assertEquals(1, readCount.get())

        currentFlag.set(false)
        assertFalse(cache.refresh())
        assertEquals(2, readCount.get())

        assertFalse(cache.is24Hour())
        assertEquals(2, readCount.get())
    }

    @Test
    fun localeChangeTriggersFreshRead() {
        var activeLocale = Locale.US
        val readCount = AtomicInteger(0)
        val cache =
            ClockFormatCache(
                readIs24Hour = {
                    readCount.incrementAndGet()
                    activeLocale == Locale.FRANCE
                },
                localeProvider = { activeLocale },
            )

        assertFalse(cache.is24Hour())
        assertEquals(1, readCount.get())

        activeLocale = Locale.FRANCE
        assertTrue(cache.is24Hour())
        assertEquals(2, readCount.get())

        assertTrue(cache.is24Hour())
        assertEquals(2, readCount.get())
    }

    @Test
    fun readerExceptionFallsBackToTwentyFourHour() {
        val cache =
            ClockFormatCache(
                readIs24Hour = { throw IllegalStateException("Mock context has no resources") },
                localeProvider = { Locale.US },
            )

        assertTrue(cache.is24Hour())
        assertTrue(cache.refresh())
    }

    @Test
    fun chatPositionFlowExecutesZeroClockLookupsWhileHoldingMapLocks() {
        val chatMap = mutableMapOf<Long, ChatModel>()
        val pendingChats = mutableMapOf<Long, ChatModel>()
        val chat =
            ChatModel(
                id = 42L,
                title = "Alice",
                lastMessage = "hi",
                time = "09:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "A",
            )
        chatMap[42L] = chat
        pendingChats[42L] = chat

        val readerCalls = AtomicInteger(0)
        val calledUnderLock = AtomicBoolean(false)
        val cache =
            ClockFormatCache(
                readIs24Hour = {
                    if (Thread.holdsLock(chatMap) || Thread.holdsLock(pendingChats)) {
                        calledUnderLock.set(true)
                    }
                    readerCalls.incrementAndGet()
                    true
                },
                localeProvider = { Locale.US },
            )

        // Warm cache before ChatPositionFlow updates arrive.
        assertTrue(cache.is24Hour())
        assertEquals(1, readerCalls.get())

        val flow =
            ChatPositionFlow(
                chatMap = chatMap,
                pendingChats = pendingChats,
                extractMessageTextForMessage = { "hello" },
                formatTime = { millis -> formatTimeOfDay(millis, cache.is24Hour()) },
                scheduleChatListFlush = {},
            )

        val msg =
            TdApi.Message().apply {
                id = 100L
                date = 1_765_000_000
            }
        repeat(50) {
            flow.updateChatLastMessage(42L, msg)
        }

        assertFalse("Clock format reader must not be invoked while holding chatMap/pendingChats lock", calledUnderLock.get())
        assertEquals(1, readerCalls.get())
    }

    @Test
    fun batchMeasurementsShowIpcReductionFromNToOne() {
        val sampleMillis = 1_765_000_000_000L

        fun measureScenario(
            name: String,
            count: Int,
            isContactsMenu: Boolean = false,
        ) {
            val uncachedCalls = AtomicInteger(0)
            val uncachedReader = {
                uncachedCalls.incrementAndGet()
                true
            }
            val t0 = System.nanoTime()
            repeat(count) {
                if (isContactsMenu) {
                    formatLastSeenMillis(sampleMillis, nowMillis = sampleMillis + 60_000L, is24Hour = uncachedReader())
                } else {
                    formatTimeOfDay(sampleMillis, uncachedReader())
                }
            }
            val uncachedUs = (System.nanoTime() - t0) / 1_000L

            val cachedCalls = AtomicInteger(0)
            val cache =
                ClockFormatCache(
                    readIs24Hour = {
                        cachedCalls.incrementAndGet()
                        true
                    },
                    localeProvider = { Locale.US },
                )
            val t1 = System.nanoTime()
            repeat(count) {
                if (isContactsMenu) {
                    formatLastSeenMillis(sampleMillis, nowMillis = sampleMillis + 60_000L, is24Hour = cache.is24Hour())
                } else {
                    formatTimeOfDay(sampleMillis, cache.is24Hour())
                }
            }
            val cachedUs = (System.nanoTime() - t1) / 1_000L

            println(
                "ClockFormatBenchmark[$name]: uncachedCalls=${uncachedCalls.get()} (${uncachedUs}us) " +
                    "-> cachedCalls=${cachedCalls.get()} (${cachedUs}us)",
            )
            assertEquals(count, uncachedCalls.get())
            assertEquals(1, cachedCalls.get())
        }

        measureScenario("100-message-batch", 100)
        measureScenario("100-chat-hydration", 100)
        measureScenario("50-contact-menu", 50, isContactsMenu = true)
    }
}
