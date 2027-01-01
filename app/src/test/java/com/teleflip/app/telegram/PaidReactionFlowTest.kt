package com.teleflip.app.telegram

import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.PaidReactorSummary
import com.teleflip.app.model.StarsPaymentErrorMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class PaidReactionFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + testDispatcher)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun toggleMessageReactionNeverRemovesOrAddsPaidReaction() {
        val mockClient = Mockito.mock(Client::class.java)
        val sentQueries = mutableListOf<TdApi.Function<*>>()
        val initialMessage =
            MessageModel(
                id = 10L,
                chatId = -1001L,
                senderName = "Channel",
                text = "Post",
                time = "12:00",
                isOutbound = false,
                reactions = listOf(MessageReactionSummary(ReactionMapper.PAID_KEY, totalCount = 5, isChosen = true)),
            )
        val messages = MutableStateFlow(mapOf(-1001L to listOf(initialMessage)))
        val flow =
            ReactionsFlow(
                scope = scope,
                tdClient = { mockClient },
                messages = messages,
                connectionState = MutableStateFlow("Ready"),
                sendQuery = { fn ->
                    sentQueries.add(fn)
                    TdApi.Ok()
                },
                resolveSenderName = { "" },
                reportOperationError = {},
            )

        flow.toggleMessageReaction(-1001L, 10L, ReactionMapper.PAID_KEY)

        Mockito.verifyNoInteractions(mockClient)
        assertTrue(sentQueries.isEmpty())
        assertEquals(initialMessage.reactions, messages.value[-1001L]?.first()?.reactions)
    }

    @Test
    fun addPaidMessageReactionSendsPendingAndCommitAndUpdatesOptimistically() {
        val mockClient = Mockito.mock(Client::class.java)
        val sentQueries = mutableListOf<TdApi.Function<*>>()
        val initialMessage =
            MessageModel(
                id = 20L,
                chatId = -1002L,
                senderName = "Channel",
                text = "Post",
                time = "12:00",
                isOutbound = false,
                reactions = listOf(MessageReactionSummary(ReactionMapper.PAID_KEY, totalCount = 5, isChosen = false)),
            )
        val messages = MutableStateFlow(mapOf(-1002L to listOf(initialMessage)))
        val flow =
            ReactionsFlow(
                scope = scope,
                tdClient = { mockClient },
                messages = messages,
                connectionState = MutableStateFlow("Ready"),
                sendQuery = { fn ->
                    sentQueries.add(fn)
                    TdApi.Ok()
                },
                resolveSenderName = { "" },
                reportOperationError = {},
            )

        val latch = CountDownLatch(1)
        var callbackSuccess: Boolean? = null
        var callbackError: String? = "unset"
        flow.addPaidMessageReaction(
            chatId = -1002L,
            messageId = 20L,
            starCount = 50L,
            type = PaidReactionSenderChoice.Anonymous,
        ) { success, error ->
            callbackSuccess = success
            callbackError = error
            latch.countDown()
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS))

        assertEquals(true, callbackSuccess)
        assertNull(callbackError)
        assertEquals(2, sentQueries.size)
        val addFn = sentQueries[0] as TdApi.AddPendingPaidMessageReaction
        assertEquals(-1002L, addFn.chatId)
        assertEquals(20L, addFn.messageId)
        assertEquals(50L, addFn.starCount)
        assertTrue(addFn.type is TdApi.PaidReactionTypeAnonymous)
        val commitFn = sentQueries[1] as TdApi.CommitPendingPaidMessageReactions
        assertEquals(-1002L, commitFn.chatId)
        assertEquals(20L, commitFn.messageId)

        val updatedPaid = messages.value[-1002L]?.first()?.reactions?.find { it.key == ReactionMapper.PAID_KEY }
        assertEquals(55, updatedPaid?.totalCount)
        assertEquals(true, updatedPaid?.isChosen)
    }

    @Test
    fun addPaidMessageReactionSurfacesLowBalanceErrorAndCleansUpPending() {
        val mockClient = Mockito.mock(Client::class.java)
        val sentQueries = mutableListOf<TdApi.Function<*>>()
        val flow =
            ReactionsFlow(
                scope = scope,
                tdClient = { mockClient },
                messages = MutableStateFlow(emptyMap()),
                connectionState = MutableStateFlow("Ready"),
                sendQuery = { fn ->
                    sentQueries.add(fn)
                    if (fn is TdApi.CommitPendingPaidMessageReactions) {
                        TdApi.Error(400, "BALANCE_TOO_LOW")
                    } else {
                        TdApi.Ok()
                    }
                },
                resolveSenderName = { "" },
                reportOperationError = {},
            )

        val latch = CountDownLatch(1)
        var callbackSuccess: Boolean? = null
        var callbackError: String? = null
        flow.addPaidMessageReaction(
            chatId = -1003L,
            messageId = 30L,
            starCount = 100L,
            type = PaidReactionSenderChoice.Regular,
        ) { success, error ->
            callbackSuccess = success
            callbackError = error
            latch.countDown()
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS))

        assertEquals(false, callbackSuccess)
        assertEquals("BALANCE_TOO_LOW", callbackError)
        assertTrue(StarsPaymentErrorMatcher.isInsufficientStarsError(callbackError))
        assertTrue(sentQueries.any { it is TdApi.RemovePendingPaidMessageReactions })
    }

    @Test
    fun setPaidMessageReactionTypeUpdatesPrivacyAndPaidReactors() {
        val mockClient = Mockito.mock(Client::class.java)
        val sentQueries = mutableListOf<TdApi.Function<*>>()
        val initialMessage =
            MessageModel(
                id = 40L,
                chatId = -1004L,
                senderName = "Channel",
                text = "Post",
                time = "12:00",
                isOutbound = false,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        paidReactors =
                            listOf(
                                PaidReactorSummary(
                                    senderId = 101L,
                                    isChatSender = false,
                                    senderName = "Alice",
                                    starCount = 25L,
                                    isTop = true,
                                    isMe = true,
                                    isAnonymous = false,
                                ),
                            ),
                    ),
            )
        val messages = MutableStateFlow(mapOf(-1004L to listOf(initialMessage)))
        val flow =
            ReactionsFlow(
                scope = scope,
                tdClient = { mockClient },
                messages = messages,
                connectionState = MutableStateFlow("Ready"),
                sendQuery = { fn ->
                    sentQueries.add(fn)
                    TdApi.Ok()
                },
                resolveSenderName = { "" },
                reportOperationError = {},
            )

        val latch = CountDownLatch(1)
        var callbackSuccess: Boolean? = null
        flow.setPaidMessageReactionType(
            chatId = -1004L,
            messageId = 40L,
            type = PaidReactionSenderChoice.Anonymous,
        ) { success, _ ->
            callbackSuccess = success
            latch.countDown()
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS))

        assertEquals(true, callbackSuccess)
        assertEquals(1, sentQueries.size)
        val setFn = sentQueries[0] as TdApi.SetPaidMessageReactionType
        assertEquals(-1004L, setFn.chatId)
        assertEquals(40L, setFn.messageId)
        assertTrue(setFn.type is TdApi.PaidReactionTypeAnonymous)

        val updatedReactor = messages.value[-1004L]?.first()?.paidReactors?.first()
        assertEquals(true, updatedReactor?.isAnonymous)
        assertEquals("Anonymous", updatedReactor?.senderName)
    }

    @Test
    fun insufficientStarsErrorMatcherRecognizesLowBalanceVariants() {
        assertTrue(StarsPaymentErrorMatcher.isInsufficientStarsError("BALANCE_TOO_LOW"))
        assertTrue(StarsPaymentErrorMatcher.isInsufficientStarsError("STARS_BALANCE_TOO_LOW"))
        assertTrue(StarsPaymentErrorMatcher.isInsufficientStarsError("Not enough stars to react"))
        assertFalse(StarsPaymentErrorMatcher.isInsufficientStarsError("MESSAGE_NOT_FOUND"))
        assertFalse(StarsPaymentErrorMatcher.isInsufficientStarsError(null))
    }
}
