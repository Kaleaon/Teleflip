package com.teleflip.app.telegram

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TelegramManagerReactionsTest {
    private lateinit var context: Context
    private lateinit var manager: TelegramManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        manager = TelegramManager(context)
        manager.setConnectionStateForTesting("Ready")
    }

    @After
    fun tearDown() {
        manager.setTdClientForTesting(null)
    }

    private fun <T> anyKotlin(): T {
        Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    @Test
    fun updateMessageInteractionInfoSyncsReactionsAndCanGetAdded() {
        val initial =
            MessageModel(
                id = 50L,
                chatId = 10L,
                senderName = "Alice",
                text = "Hello",
                time = "10:00",
                isOutbound = false,
            )
        manager.setMessagesForTesting(mapOf(10L to listOf(initial)))

        val reaction =
            TdApi.MessageReaction(
                TdApi.ReactionTypeEmoji("🔥"),
                4,
                true,
                TdApi.MessageSenderUser(1L),
                arrayOf(TdApi.MessageSenderUser(1L), TdApi.MessageSenderUser(2L)),
            )
        val update =
            TdApi.UpdateMessageInteractionInfo(
                10L,
                50L,
                TdApi.MessageInteractionInfo(
                    12,
                    1,
                    null,
                    TdApi.MessageReactions(arrayOf(reaction), false, emptyArray(), true),
                ),
            )

        manager.onResult(update)

        val updated = manager.messages.value[10L]?.first()
        assertNotNull(updated)
        assertEquals(12, updated?.viewCount)
        assertEquals(1, updated?.forwardCount)
        assertTrue(updated?.canGetAddedReactions == true)
        assertEquals(
            listOf(MessageReactionSummary("🔥", totalCount = 4, isChosen = true, recentSenderIds = listOf(1L, 2L))),
            updated?.reactions,
        )
    }

    @Test
    fun toggleMessageReactionUsesIsChosenAppliesOptimisticUpdateAndRevertsOnError() {
        val mockClient = Mockito.mock(Client::class.java)
        var capturedFunction: TdApi.Function<*>? = null
        var capturedHandler: Client.ResultHandler? = null
        Mockito.doAnswer { invocation ->
            capturedFunction = invocation.getArgument(0)
            capturedHandler = invocation.getArgument(1)
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        manager.setTdClientForTesting(mockClient)

        // Message already has 👍 from 2 others, not chosen by current user
        val initial =
            MessageModel(
                id = 100L,
                chatId = 20L,
                senderName = "Bob",
                text = "Group post",
                time = "11:00",
                isOutbound = false,
                reactions = listOf(MessageReactionSummary("👍", totalCount = 2, isChosen = false)),
            )
        manager.setMessagesForTesting(mapOf(20L to listOf(initial)))

        // Toggling 👍 must ADD (not remove) because isChosen is false
        manager.toggleMessageReaction(20L, 100L, "👍")

        assertTrue("Should dispatch AddMessageReaction", capturedFunction is TdApi.AddMessageReaction)
        val optimistic = manager.messages.value[20L]?.first()?.reactions
        assertEquals(
            listOf(MessageReactionSummary("👍", totalCount = 3, isChosen = true)),
            optimistic,
        )

        // TDLib returns error -> must revert back to previous state
        capturedHandler?.onResult(TdApi.Error(400, "REACTION_INVALID"))
        val reverted = manager.messages.value[20L]?.first()?.reactions
        assertEquals(
            listOf(MessageReactionSummary("👍", totalCount = 2, isChosen = false)),
            reverted,
        )
    }

    @Test
    fun toggleMessageReactionRemovesWhenChosen() {
        val mockClient = Mockito.mock(Client::class.java)
        var capturedFunction: TdApi.Function<*>? = null
        var capturedHandler: Client.ResultHandler? = null
        Mockito.doAnswer { invocation ->
            capturedFunction = invocation.getArgument(0)
            capturedHandler = invocation.getArgument(1)
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        manager.setTdClientForTesting(mockClient)

        val initial =
            MessageModel(
                id = 101L,
                chatId = 20L,
                senderName = "Bob",
                text = "Group post",
                time = "11:01",
                isOutbound = false,
                reactions = listOf(MessageReactionSummary("👍", totalCount = 2, isChosen = true)),
            )
        manager.setMessagesForTesting(mapOf(20L to listOf(initial)))

        manager.toggleMessageReaction(20L, 101L, "👍")

        assertTrue("Should dispatch RemoveMessageReaction", capturedFunction is TdApi.RemoveMessageReaction)
        val optimistic = manager.messages.value[20L]?.first()?.reactions
        assertEquals(
            listOf(MessageReactionSummary("👍", totalCount = 1, isChosen = false)),
            optimistic,
        )

        capturedHandler?.onResult(TdApi.Ok())
        val afterOk = manager.messages.value[20L]?.first()?.reactions
        assertEquals(
            listOf(MessageReactionSummary("👍", totalCount = 1, isChosen = false)),
            afterOk,
        )
    }

    @Test
    fun fetchAvailableReactionsFallsBackWhenOffline() {
        manager.setConnectionStateForTesting("Offline")
        var result: AvailableReactionsResult? = null
        manager.fetchAvailableReactions(1L, 2L) { result = it }
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(result)
        assertTrue(result!!.fromFallback)
        assertEquals(8, result!!.options.size)
        assertFalse(result!!.options.isEmpty())
    }

    @Test
    fun updateDefaultReactionTypeSyncsEmojiAndFallsBackForCustomOrEmpty() {
        assertEquals("👍", manager.defaultReactionEmoji.value)

        manager.onResult(TdApi.UpdateDefaultReactionType(TdApi.ReactionTypeEmoji("❤️")))
        assertEquals("❤️", manager.defaultReactionEmoji.value)

        manager.onResult(TdApi.UpdateDefaultReactionType(TdApi.ReactionTypeCustomEmoji(12345L)))
        assertEquals("👍", manager.defaultReactionEmoji.value)

        manager.onResult(TdApi.UpdateDefaultReactionType(TdApi.ReactionTypeEmoji("🔥")))
        assertEquals("🔥", manager.defaultReactionEmoji.value)

        manager.onResult(TdApi.UpdateDefaultReactionType(TdApi.ReactionTypeEmoji("")))
        assertEquals("👍", manager.defaultReactionEmoji.value)
    }

    @Test
    fun setDefaultReactionTypeDispatchesTdApiAndRevertsOnError() {
        val mockClient = Mockito.mock(Client::class.java)
        var capturedFunction: TdApi.Function<*>? = null
        var capturedHandler: Client.ResultHandler? = null
        Mockito.doAnswer { invocation ->
            capturedFunction = invocation.getArgument(0)
            capturedHandler = invocation.getArgument(1)
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        manager.setTdClientForTesting(mockClient)

        var callbackOk: Boolean? = null
        var callbackErr: String? = null
        manager.setDefaultReactionType("🔥") { ok, err ->
            callbackOk = ok
            callbackErr = err
        }

        assertTrue("Should dispatch SetDefaultReactionType", capturedFunction is TdApi.SetDefaultReactionType)
        val sentType = (capturedFunction as TdApi.SetDefaultReactionType).reactionType as? TdApi.ReactionTypeEmoji
        assertEquals("🔥", sentType?.emoji)
        assertEquals("🔥", manager.defaultReactionEmoji.value)

        capturedHandler?.onResult(TdApi.Error(400, "REACTION_INVALID"))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("👍", manager.defaultReactionEmoji.value)
        assertEquals(false, callbackOk)
        assertEquals("REACTION_INVALID", callbackErr)
    }

    @Test
    fun setDefaultReactionTypeCommitsOnTdApiOk() {
        val mockClient = Mockito.mock(Client::class.java)
        var capturedHandler: Client.ResultHandler? = null
        Mockito.doAnswer { invocation ->
            capturedHandler = invocation.getArgument(1)
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        manager.setTdClientForTesting(mockClient)

        var callbackOk: Boolean? = null
        manager.setDefaultReactionType("🎉") { ok, _ ->
            callbackOk = ok
        }

        assertEquals("🎉", manager.defaultReactionEmoji.value)

        capturedHandler?.onResult(TdApi.Ok())
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("🎉", manager.defaultReactionEmoji.value)
        assertEquals(true, callbackOk)
    }
}
