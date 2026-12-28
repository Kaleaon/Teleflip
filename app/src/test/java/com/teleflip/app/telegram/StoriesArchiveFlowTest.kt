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

/** Slice 561: archived-story browsing, split out of StoriesFlowTest. */
@OptIn(ExperimentalCoroutinesApi::class)
class StoriesArchiveFlowTest {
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

    @Test
    fun fetchArchivedStoriesMapsPageAndPagesByLastId() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    val photo =
                        TdApi.Story().apply {
                            id = 31
                            date = 1_800_000_000
                            content = TdApi.StoryContentPhoto()
                            caption = TdApi.FormattedText("Old one", emptyArray())
                        }
                    TdApi.Stories(9, arrayOf(photo), intArrayOf())
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )
        var entries: List<StorySummary.AlbumStoryChoice>? = null
        var total = 0
        flow.fetchArchivedStories(100L) { stories, totalCount, error ->
            assertNull(error)
            entries = stories
            total = totalCount
        }
        assertEquals(9, total)
        assertEquals(listOf(31), entries!!.map { it.storyId })
        val request = sent.single() as TdApi.GetChatArchivedStories
        assertEquals(100L to listOf(0, 100), request.chatId to listOf(request.fromStoryId, request.limit))
        // Slice 561: the next page starts after the last listed
        // story, and a negative cursor sends no request.
        flow.fetchArchivedStories(100L, 31) { _, _, error -> assertNull(error) }
        val nextPage = sent[1] as TdApi.GetChatArchivedStories
        assertEquals(31, nextPage.fromStoryId)
        var invalidError: String? = null
        flow.fetchArchivedStories(100L, -1) { _, _, error -> invalidError = error }
        assertEquals("Archive page is invalid", invalidError)
        assertEquals(2, sent.size)
    }
}
