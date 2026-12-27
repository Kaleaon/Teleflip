package com.teleflip.app.telegram

import com.teleflip.app.model.resolveForTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageExtractFlowStoryTest {
    private val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })

    @Test
    fun extractMessageTextHandlesRegularAndMentionSharedStories() {
        val shared = TdApi.MessageStory(100L, 42, false)
        assertEquals("📖 [Story]", extractFlow.extractMessageText(shared))

        val mentioned = TdApi.MessageStory(100L, 43, true)
        assertEquals("📖 [Mentioned in story]", extractFlow.extractMessageText(mentioned))
    }
}
