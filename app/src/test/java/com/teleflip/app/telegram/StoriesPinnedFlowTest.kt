package com.teleflip.app.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Slice 562: pin/unpin a chat-page story without clobbering other pins. */
@OptIn(ExperimentalCoroutinesApi::class)
class StoriesPinnedFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        testScope = CoroutineScope(SupervisorJob() + testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun flowWithPinned(
        pinned: IntArray,
        sent: MutableList<TdApi.Function<*>>,
    ) = StoriesFlow(
        scope = testScope,
        sendQuery = { fn ->
            sent.add(fn)
            if (fn is TdApi.GetChatPostedToChatPageStories) {
                TdApi.Stories(pinned.size, emptyArray(), pinned)
            } else {
                TdApi.Ok()
            }
        },
        hasClient = { true },
        downloadFileSuspending = { null },
    )

    @Test
    fun pinningKeepsExistingPinnedStories() {
        val sent = mutableListOf<TdApi.Function<*>>()
        var result: Boolean? = null
        flowWithPinned(intArrayOf(7, 9), sent).togglePinnedStory(100L, 11) { pinned, error ->
            assertNull(error)
            result = pinned
        }
        assertEquals(true, result)
        val fetch = sent[0] as TdApi.GetChatPostedToChatPageStories
        assertEquals(100L to 0, fetch.chatId to fetch.fromStoryId)
        val set = sent[1] as TdApi.SetChatPinnedStories
        assertEquals(100L, set.chatId)
        assertEquals(listOf(7, 9, 11), set.storyIds.toList())
    }

    @Test
    fun unpinningKeepsTheOtherPinnedStories() {
        val sent = mutableListOf<TdApi.Function<*>>()
        var result: Boolean? = null
        flowWithPinned(intArrayOf(7, 9), sent).togglePinnedStory(100L, 7) { pinned, error ->
            assertNull(error)
            result = pinned
        }
        assertEquals(false, result)
        val set = sent[1] as TdApi.SetChatPinnedStories
        assertEquals(listOf(9), set.storyIds.toList())
        // An invalid story id sends no request at all.
        var invalidError: String? = null
        flowWithPinned(intArrayOf(), sent).togglePinnedStory(100L, 0) { _, error -> invalidError = error }
        assertEquals("Story is invalid", invalidError)
        assertEquals(2, sent.size)
    }
}
