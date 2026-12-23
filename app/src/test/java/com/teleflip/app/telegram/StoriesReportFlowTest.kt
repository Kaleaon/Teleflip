package com.teleflip.app.telegram

import com.teleflip.app.model.ReportChatPolicy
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Slice 563: ReportStory step flow mapped onto ReportChatPolicy.Step. */
@OptIn(ExperimentalCoroutinesApi::class)
class StoriesReportFlowTest {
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

    private fun flowReturning(
        result: TdApi.ReportStoryResult,
        sent: MutableList<TdApi.Function<*>>,
    ) = StoriesFlow(
        scope = testScope,
        sendQuery = { fn ->
            sent.add(fn)
            result
        },
        hasClient = { true },
        downloadFileSuspending = { null },
    )

    @Test
    fun optionStepCarriesTelegramOptions() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val result =
            TdApi.ReportStoryResultOptionRequired(
                "Why?",
                arrayOf(TdApi.ReportOption(byteArrayOf(1), "Spam")),
            )
        var step: ReportChatPolicy.Step? = null
        flowReturning(result, sent).reportStory(100L, 11, ByteArray(0), "") { s, error ->
            assertNull(error)
            step = s
        }
        val request = sent.single() as TdApi.ReportStory
        assertEquals(100L, request.storyPosterChatId)
        assertEquals(11, request.storyId)
        val choose = step as ReportChatPolicy.Step.ChooseOption
        assertEquals("Why?", choose.title)
        assertEquals("Spam", choose.options.single().text)
        assertTrue(ReportChatPolicy.STORY_MENU_LABEL.contains("Report this story"))
    }

    @Test
    fun doneAndInvalidStoryId() {
        val sent = mutableListOf<TdApi.Function<*>>()
        var step: ReportChatPolicy.Step? = null
        flowReturning(TdApi.ReportStoryResultOk(), sent).reportStory(100L, 11, byteArrayOf(1), "bad") { s, _ -> step = s }
        assertEquals(ReportChatPolicy.Step.Done, step)
        var invalidError: String? = null
        flowReturning(TdApi.ReportStoryResultOk(), sent).reportStory(100L, 0, ByteArray(0), "") { _, error ->
            invalidError = error
        }
        assertEquals("Story is invalid", invalidError)
        assertEquals(1, sent.size)
    }
}
