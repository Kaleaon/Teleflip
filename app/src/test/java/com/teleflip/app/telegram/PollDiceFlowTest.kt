package com.teleflip.app.telegram

import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PollDiceFlowTest {
    private fun flow(
        dispatched: MutableList<TdApi.SendMessage> = mutableListOf(),
        response: TdApi.Object = TdApi.Ok(),
        queries: MutableList<TdApi.Function<*>> = mutableListOf(),
    ): PollDiceFlow =
        PollDiceFlow(
            tdClient = { null },
            createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
            dispatchMessage = { dispatched.add(it) },
            reportOperationError = {},
            sendQuery = { query ->
                queries.add(query)
                response
            },
            resolveSenderName = { "" },
        )

    @Test
    fun regularPollCarriesAllowAddingOptionsChoice() {
        val dispatched = mutableListOf<TdApi.SendMessage>()
        flow(dispatched).sendPoll(
            chatId = 55L,
            question = "Lunch?",
            options = listOf("Soup", "Salad"),
            allowAddingOptions = true,
        )
        val content = dispatched.single().inputMessageContent as TdApi.InputMessagePoll
        val type = content.type as TdApi.InputPollTypeRegular
        assertTrue(type.allowAddingOptions)
        assertEquals("Lunch?", content.question.text)
        assertEquals(listOf("Soup", "Salad"), content.options.map { it.text.text })
    }

    @Test
    fun regularPollDefaultsToNoAddedOptions() {
        val dispatched = mutableListOf<TdApi.SendMessage>()
        flow(dispatched).sendPoll(
            chatId = 55L,
            question = "Lunch?",
            options = listOf("Soup", "Salad"),
        )
        val content = dispatched.single().inputMessageContent as TdApi.InputMessagePoll
        val type = content.type as TdApi.InputPollTypeRegular
        assertFalse(type.allowAddingOptions)
    }

    @Test
    fun addPollOptionSendsTrimmedOption() =
        runBlocking {
            val queries = mutableListOf<TdApi.Function<*>>()
            val result = flow(response = TdApi.Ok(), queries = queries).addPollOption(55L, 99L, "  Green ")
            assertTrue(result.isSuccess)
            val request = queries.single() as TdApi.AddPollOption
            assertEquals(55L, request.chatId)
            assertEquals(99L, request.messageId)
            assertEquals("Green", request.option.text.text)
        }

    @Test
    fun addPollOptionReportsServerRefusal() =
        runBlocking {
            val result =
                flow(response = TdApi.Error(400, "POLL_OPTION_ADD_FORBIDDEN"))
                    .addPollOption(55L, 99L, "Green")
            assertTrue(result.isFailure)
            assertEquals("POLL_OPTION_ADD_FORBIDDEN", result.exceptionOrNull()?.message)
        }

    @Test
    fun deletePollOptionSendsOptionId() =
        runBlocking {
            val queries = mutableListOf<TdApi.Function<*>>()
            val result = flow(response = TdApi.Ok(), queries = queries).deletePollOption(55L, 99L, "opt-2")
            assertTrue(result.isSuccess)
            val request = queries.single() as TdApi.DeletePollOption
            assertEquals(55L, request.chatId)
            assertEquals(99L, request.messageId)
            assertEquals("opt-2", request.optionId)
        }

    @Test
    fun deletePollOptionReportsServerRefusal() =
        runBlocking {
            val result =
                flow(response = TdApi.Error(400, "POLL_OPTION_DELETE_FORBIDDEN"))
                    .deletePollOption(55L, 99L, "opt-2")
            assertTrue(result.isFailure)
            assertEquals("POLL_OPTION_DELETE_FORBIDDEN", result.exceptionOrNull()?.message)
        }

    @Test
    fun deletePollOptionRefusesBlankWithoutRequest() =
        runBlocking {
            val queries = mutableListOf<TdApi.Function<*>>()
            val result = flow(queries = queries).deletePollOption(55L, 99L, "  ")
            assertTrue(result.isFailure)
            assertTrue(queries.isEmpty())
        }

    @Test
    fun addPollOptionRefusesBlankWithoutRequest() =
        runBlocking {
            val queries = mutableListOf<TdApi.Function<*>>()
            val result = flow(queries = queries).addPollOption(55L, 99L, "   ")
            assertTrue(result.isFailure)
            assertTrue(queries.isEmpty())
        }
}
