package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.QuoteReplyPolicy
import com.teleflip.app.model.SlowModeState
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock

class MessageSendFlowQuoteTest {
    private fun createFlow(captured: MutableList<TdApi.Function<*>>): MessageSendFlow {
        val client = mock(Client::class.java)
        doAnswer { invocation ->
            val request = invocation.arguments[0] as TdApi.Function<*>
            captured.add(request)
            null
        }.`when`(client).send(any(), any())

        return MessageSendFlow(
            tdClient = { client },
            chatMap = mutableMapOf<Long, ChatModel>(),
            slowModeStates = MutableStateFlow<Map<Long, SlowModeState>>(emptyMap()),
            forumTopicSendRefusal = { null },
            saveChatDraft = { _, _ -> },
            updateSlowModeCooldown = { _, _ -> },
            parseFormattedText = { text -> TdApi.FormattedText(text, emptyArray()) },
            createSendOptions = { _, _, _, _ -> TdApi.MessageSendOptions() },
            reportOperationError = { _ -> },
            tag = "MessageSendFlowQuoteTest",
        )
    }

    @Test
    fun sendMessage_withQuotePopulatesInputTextQuoteAndUtf16Offset() {
        val captured = mutableListOf<TdApi.Function<*>>()
        val flow = createFlow(captured)

        flow.sendMessage(
            chatId = 100L,
            text = "Answering your second question",
            replyToMessageId = 555L,
            quoteText = "Second question?",
            quotePosition = 16,
        )

        assertEquals(1, captured.size)
        val sendReq = captured.single() as TdApi.SendMessage
        val replyTo = sendReq.replyTo as TdApi.InputMessageReplyToMessage
        assertEquals(555L, replyTo.messageId)
        assertNotNull(replyTo.quote)
        assertEquals("Second question?", replyTo.quote.text.text)
        assertEquals(16, replyTo.quote.position)
    }

    @Test
    fun sendMessage_withOverLimitQuoteClampsTo1024Characters() {
        val captured = mutableListOf<TdApi.Function<*>>()
        val flow = createFlow(captured)
        val longQuote = "q".repeat(1300)

        flow.sendMessage(
            chatId = 100L,
            text = "Reply",
            replyToMessageId = 777L,
            quoteText = longQuote,
            quotePosition = 5,
        )

        val sendReq = captured.single() as TdApi.SendMessage
        val replyTo = sendReq.replyTo as TdApi.InputMessageReplyToMessage
        assertEquals(777L, replyTo.messageId)
        assertEquals(QuoteReplyPolicy.MAX_QUOTE_LENGTH, replyTo.quote.text.text.length)
        assertEquals(5, replyTo.quote.position)
    }

    @Test
    fun sendMessage_withoutQuoteLeavesInputTextQuoteNull() {
        val captured = mutableListOf<TdApi.Function<*>>()
        val flow = createFlow(captured)

        flow.sendMessage(
            chatId = 100L,
            text = "Whole-message reply",
            replyToMessageId = 888L,
        )

        val sendReq = captured.single() as TdApi.SendMessage
        val replyTo = sendReq.replyTo as TdApi.InputMessageReplyToMessage
        assertEquals(888L, replyTo.messageId)
        assertNull(replyTo.quote)
    }

    @Test
    fun sendMessage_fallsBackToWholeMessageReplyWhenQuoteReflectionFails() {
        val captured = mutableListOf<TdApi.Function<*>>()
        val flow = createFlow(captured)
        flow.quoteClassNameForTesting = "org.drinkless.tdlib.TdApi\$NonExistentInputTextQuote"

        flow.sendMessage(
            chatId = 100L,
            text = "Reply with reflection fallback",
            replyToMessageId = 999L,
            quoteText = "Quoted text",
            quotePosition = 4,
        )

        assertEquals(1, captured.size)
        val sendReq = captured.single() as TdApi.SendMessage
        assertTrue(sendReq.replyTo is TdApi.InputMessageReplyToMessage)
        val replyTo = sendReq.replyTo as TdApi.InputMessageReplyToMessage
        assertEquals(999L, replyTo.messageId)
        assertNull(replyTo.quote)
    }
}
