package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PresenceFlowSlowModeTest {
    private lateinit var testScope: CoroutineScope
    private var nowMs: Long = 100_000L
    private var activeChatId: Long = 0L

    @Before
    fun setUp() {
        val dispatcher = UnconfinedTestDispatcher()
        setTestMainDispatcher(dispatcher)
        testScope = CoroutineScope(dispatcher)
        nowMs = 100_000L
        activeChatId = 0L
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createFlow(maxSlowModeEntries: Int = 3): PresenceFlow =
        PresenceFlow(
            scope = testScope,
            tdClient = { null },
            chats = MutableStateFlow(emptyList()),
            chatMap = mutableMapOf<Long, ChatModel>(),
            pendingChats = mutableMapOf<Long, ChatModel>(),
            supergroupToChatIdMap = BoundedCache(32),
            userCache = BoundedCache(32),
            sendQuery = { TdApi.Ok() },
            updateUserCache = {},
            scheduleChatListFlush = {},
            tag = "PresenceFlowSlowModeTest",
            openChatId = { activeChatId },
            maxSlowModeEntries = maxSlowModeEntries,
            clockMs = { nowMs },
        )

    @Test
    fun updateSlowModeStateFromSupergroupInfo_ignoresZeroDelayAndRemovesExisting() {
        val flow = createFlow()
        val initialEmpty = flow.slowModeStates.value

        flow.updateSlowModeStateFromSupergroupInfo(chatId = 1L, delaySeconds = 0, expiresInSeconds = 0.0)
        assertSame(initialEmpty, flow.slowModeStates.value)
        assertTrue(flow.slowModeStates.value.isEmpty())

        flow.updateSlowModeStateFromSupergroupInfo(chatId = 1L, delaySeconds = 30, expiresInSeconds = 10.0)
        assertNotNull(flow.getSlowModeState(1L))

        // Clearing back to delaySeconds = 0 removes the entry.
        flow.updateSlowModeStateFromSupergroupInfo(chatId = 1L, delaySeconds = 0, expiresInSeconds = 0.0)
        assertNull(flow.getSlowModeState(1L))
        assertTrue(flow.slowModeStates.value.isEmpty())
    }

    @Test
    fun expiredEntries_arePrunedOnReadsAndUpdates() {
        val flow = createFlow(maxSlowModeEntries = 10)
        // Chat 1 has an active 10s cooldown, chat 2 has slow-mode configured with no active timer (expiresAt == 0).
        flow.updateSlowModeStateFromSupergroupInfo(chatId = 1L, delaySeconds = 30, expiresInSeconds = 10.0)
        flow.updateSlowModeStateFromSupergroupInfo(chatId = 2L, delaySeconds = 60, expiresInSeconds = 0.0)
        assertEquals(setOf(1L, 2L), flow.slowModeStates.value.keys)

        // Advance past chat 1's expiry.
        nowMs += 15_000L

        assertNull(flow.getSlowModeState(1L))
        assertEquals(0, flow.getSlowModeRemainingSeconds(1L))
        assertEquals(setOf(2L), flow.slowModeStates.value.keys)
        assertNotNull(flow.getSlowModeState(2L))

        // Add chat 3 with 5s cooldown, advance past expiry, and verify update prunes it.
        flow.updateSlowModeCooldown(chatId = 3L, seconds = 5)
        assertEquals(setOf(2L, 3L), flow.slowModeStates.value.keys)

        nowMs += 6_000L
        flow.updateSlowModeCooldown(chatId = 4L, seconds = 20)
        assertEquals(setOf(2L, 4L), flow.slowModeStates.value.keys)
    }

    @Test
    fun slowModeStates_enforcesLruCap() {
        val flow = createFlow(maxSlowModeEntries = 3)
        for (chatId in 1L..4L) {
            flow.updateSlowModeStateFromSupergroupInfo(chatId = chatId, delaySeconds = 30, expiresInSeconds = 20.0)
        }
        assertEquals(setOf(2L, 3L, 4L), flow.slowModeStates.value.keys)

        // Updating chat 2 moves it to newest; inserting chat 5 evicts chat 3.
        flow.updateSlowModeCooldown(chatId = 2L, seconds = 25)
        flow.updateSlowModeCooldown(chatId = 5L, seconds = 25)
        assertEquals(setOf(2L, 4L, 5L), flow.slowModeStates.value.keys)
    }

    @Test
    fun onTrimMemory_retainsOnlyActiveChatAtLookupLevel() {
        val flow = createFlow(maxSlowModeEntries = 10)
        flow.updateSlowModeStateFromSupergroupInfo(chatId = 1L, delaySeconds = 30, expiresInSeconds = 20.0)
        flow.updateSlowModeStateFromSupergroupInfo(chatId = 2L, delaySeconds = 60, expiresInSeconds = 20.0)
        activeChatId = 2L

        @Suppress("DEPRECATION")
        flow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(setOf(1L, 2L), flow.slowModeStates.value.keys)

        @Suppress("DEPRECATION")
        flow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(setOf(2L), flow.slowModeStates.value.keys)

        // When no chat is open, trim clears all entries.
        activeChatId = 0L
        @Suppress("DEPRECATION")
        flow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTrue(flow.slowModeStates.value.isEmpty())
    }
}
