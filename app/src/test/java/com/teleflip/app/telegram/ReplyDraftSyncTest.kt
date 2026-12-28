package com.teleflip.app.telegram

import com.teleflip.app.model.ChatDraft
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.resolveForTest
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import java.util.concurrent.ConcurrentHashMap

class ReplyDraftSyncTest {
    @Test
    fun testMessageExtractFlowPreservesMentionNameUserId() {
        val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })
        val content =
            TdApi.MessageText(
                TdApi.FormattedText(
                    "Hello Alex",
                    arrayOf(TdApi.TextEntity(6, 4, TdApi.TextEntityTypeMentionName(98765L))),
                ),
                null,
                null,
            )

        val formatting = extractFlow.extractFormatting(content)
        assertEquals(1, formatting.size)
        assertEquals("mention", formatting[0].kind)
        assertEquals(98765L, formatting[0].userId)
    }

    @Test
    fun testDraftFlowSavesReplyAndQuotedReplyInTdDraftMessage() {
        val drafts = ConcurrentHashMap<Long, ChatDraft>()
        val chats = ConcurrentHashMap<Long, ChatModel>()
        chats[5L] = ChatModel(5L, "Design Team", "Hi", "10:00", 0, ChatType.GROUP, "DT")
        val mockClient = mock(Client::class.java)
        val flow =
            DraftFlow(
                chatDrafts = drafts,
                mutateChat = { id, transform ->
                    val cur = chats[id] ?: return@DraftFlow false
                    chats[id] = transform(cur)
                    true
                },
                parseFormattedText = { text -> TdApi.FormattedText(text, emptyArray()) },
                tdClient = { mockClient },
                resultHandler = Client.ResultHandler {},
            )

        flow.saveChatDraft(
            chatId = 5L,
            draftText = "On it, checking now",
            replyToMessageId = 777L,
            quoteText = "Ping @alex about #weekend deploy",
            quotePosition = 5,
        )

        val stored = flow.getChatDraftState(5L)
        assertNotNull(stored)
        assertEquals("On it, checking now", stored?.text)
        assertEquals(777L, stored?.replyToMessageId)
        assertEquals("Ping @alex about #weekend deploy", stored?.quoteText)
        assertEquals(5, stored?.quotePosition)
        assertEquals("On it, checking now", chats[5L]?.draftText)

        val captor = ArgumentCaptor.forClass(TdApi.SetChatDraftMessage::class.java)
        verify(mockClient).send(captor.capture(), org.mockito.Mockito.any())
        val sentDraft = captor.value.draftMessage
        assertNotNull(sentDraft)
        val replyTo = sentDraft.replyTo as TdApi.InputMessageReplyToMessage
        assertEquals(777L, replyTo.messageId)
        assertEquals("Ping @alex about #weekend deploy", replyTo.quote.text.text)
        assertEquals(5, replyTo.quote.position)

        // Reply-only draft (empty text) still persists and sends DraftMessage
        reset(mockClient)
        flow.saveChatDraft(chatId = 5L, draftText = "", replyToMessageId = 888L)
        assertEquals(888L, flow.getChatDraftState(5L)?.replyToMessageId)
        verify(mockClient).send(captor.capture(), org.mockito.Mockito.any())
        assertNotNull(captor.value.draftMessage)
        assertEquals(888L, (captor.value.draftMessage.replyTo as TdApi.InputMessageReplyToMessage).messageId)

        // Clearing both text and reply sends null DraftMessage
        reset(mockClient)
        flow.saveChatDraft(chatId = 5L, draftText = "")
        assertNull(flow.getChatDraftState(5L))
        verify(mockClient).send(captor.capture(), org.mockito.Mockito.any())
        assertNull(captor.value.draftMessage)
    }

    @Test
    fun testFromTdDraftParsesReplyTargetAndQuote() {
        val tdDraft =
            TdApi.DraftMessage(
                TdApi.InputMessageReplyToMessage(
                    4242L,
                    TdApi.InputTextQuote(TdApi.FormattedText("quoted text", emptyArray()), emptyArray(), 12),
                    0,
                    "",
                ),
                123456,
                TdApi.DraftMessageContentText(TdApi.FormattedText("  reply body  ", emptyArray()), null),
                987654L,
                null,
            )

        val parsed = DraftFlow.fromTdDraft(tdDraft)
        assertEquals("reply body", parsed.text)
        assertEquals(4242L, parsed.replyToMessageId)
        assertEquals("quoted text", parsed.quoteText)
        assertEquals(12, parsed.quotePosition)
        assertEquals(987654L, parsed.effectId)

        val empty = DraftFlow.fromTdDraft(null)
        assertTrue(empty.isEmpty)
    }

    @Test
    fun testLocalResavePreservesSyncedDraftEffect() {
        val drafts = ConcurrentHashMap<Long, ChatDraft>()
        val chats = ConcurrentHashMap<Long, ChatModel>()
        chats[5L] = ChatModel(5L, "Design Team", "Hi", "10:00", 0, ChatType.GROUP, "DT")
        val mockClient = mock(Client::class.java)
        val flow =
            DraftFlow(
                chatDrafts = drafts,
                mutateChat = { id, transform ->
                    val cur = chats[id] ?: return@DraftFlow false
                    chats[id] = transform(cur)
                    true
                },
                parseFormattedText = { text -> TdApi.FormattedText(text, emptyArray()) },
                tdClient = { mockClient },
                resultHandler = Client.ResultHandler {},
            )
        flow.handleChatDraftUpdated(5L, ChatDraft(text = "from desktop", effectId = 987654L))
        flow.saveChatDraft(chatId = 5L, draftText = "edited on flip")
        assertEquals(987654L, flow.getChatDraftState(5L)?.effectId)
        val captor = ArgumentCaptor.forClass(TdApi.SetChatDraftMessage::class.java)
        verify(mockClient).send(captor.capture(), org.mockito.Mockito.any())
        assertEquals(987654L, captor.value.draftMessage.effectId)
    }

    @Test
    fun testLocalResavePreservesSyncedSuggestedPost() {
        val tdDraft =
            TdApi.DraftMessage(
                null,
                123456,
                TdApi.DraftMessageContentText(TdApi.FormattedText("paid post", emptyArray()), null),
                0L,
                TdApi.InputSuggestedPostInfo(TdApi.SuggestedPostPriceStar(250L), 1893456000),
            )
        val parsed = DraftFlow.fromTdDraft(tdDraft)
        assertEquals(250L, parsed.suggestedPostStarCount)
        assertEquals(0L, parsed.suggestedPostGramCentCount)
        assertEquals(1893456000, parsed.suggestedPostSendDate)

        val drafts = ConcurrentHashMap<Long, ChatDraft>()
        val mockClient = mock(Client::class.java)
        val flow =
            DraftFlow(
                chatDrafts = drafts,
                mutateChat = { _, _ -> true },
                parseFormattedText = { text -> TdApi.FormattedText(text, emptyArray()) },
                tdClient = { mockClient },
                resultHandler = Client.ResultHandler {},
            )
        flow.handleChatDraftUpdated(5L, parsed)
        flow.saveChatDraft(chatId = 5L, draftText = "paid post edited")
        assertEquals(250L, flow.getChatDraftState(5L)?.suggestedPostStarCount)
        assertEquals(1893456000, flow.getChatDraftState(5L)?.suggestedPostSendDate)
        val captor = ArgumentCaptor.forClass(TdApi.SetChatDraftMessage::class.java)
        verify(mockClient).send(captor.capture(), org.mockito.Mockito.any())
        val sentInfo = requireNotNull(captor.value.draftMessage.suggestedPostInfo)
        assertEquals(250L, (sentInfo.price as TdApi.SuggestedPostPriceStar).starCount)
        assertEquals(1893456000, sentInfo.sendDate)
    }
}
