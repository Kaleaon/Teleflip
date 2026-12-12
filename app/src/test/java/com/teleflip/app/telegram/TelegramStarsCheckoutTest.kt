package com.teleflip.app.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class TelegramStarsCheckoutTest {
    private lateinit var manager: TelegramManager
    private val requests = mutableListOf<TdApi.Function<*>>()
    private var paymentResponse: TdApi.Object = TdApi.PaymentResult(true, "")

    @Before fun setUp() {
        manager = TelegramManager(ApplicationProvider.getApplicationContext<Context>())
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(request)
            when (request) {
                is TdApi.GetPaymentForm -> handler.onResult(TdApi.PaymentForm(123L, TdApi.PaymentFormTypeStars(25), 0, null))
                is TdApi.SendPaymentForm -> handler.onResult(paymentResponse)
                is TdApi.GetMessage -> handler.onResult(TdApi.Error(404, "Not cached yet"))
            }
            null
        }.`when`(client).send(any(), any())
    }

    @Test fun quotedServerPriceRequiresSeparateConfirmationAndPaysOnlyOnce() {
        var quote: TelegramManager.PaidMediaQuote? = null
        manager.quotePaidMedia(10, 20) { result, _ -> quote = result }
        assertEquals(25L, quote?.stars)
        assertTrue(requests.none { it is TdApi.SendPaymentForm })
        var paid = false
        manager.purchasePaidMedia(quote!!) { result, _ -> paid = result }
        assertTrue(paid)
        manager.purchasePaidMedia(quote!!) { result, _ -> assertFalse(result) }
        val payment = requests.filterIsInstance<TdApi.SendPaymentForm>().single()
        assertEquals(123L, payment.paymentFormId)
        val invoice = payment.inputInvoice as TdApi.InputInvoiceMessage
        assertEquals(10L, invoice.chatId)
        assertEquals(20L, invoice.messageId)
    }

    @Test fun serverErrorOrVerificationDoesNotClaimPaymentSucceeded() {
        for (response in listOf(TdApi.Error(400, "BALANCE_TOO_LOW"), TdApi.PaymentResult(false, "https://example.com/verify"))) {
            paymentResponse = response
            manager.quotePaidMedia(10, 20) { quote, _ ->
                manager.purchasePaidMedia(quote!!) { paid, error ->
                    assertFalse(paid)
                    assertTrue(!error.isNullOrBlank())
                }
            }
        }
        assertTrue(requests.none { it is TdApi.GetMessage })
    }

    @Test fun classifiesInsufficientStarsErrorsAccurately() {
        val lowBalance = TelegramManager.classifyStarsPaymentError(TdApi.Error(400, "BALANCE_TOO_LOW"), requiredStars = 50L)
        assertEquals(TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS, lowBalance.kind)
        assertEquals(50L, lowBalance.requiredStars)

        val starsLow = TelegramManager.classifyStarsPaymentError(TdApi.Error(400, "STARS_BALANCE_TOO_LOW"), requiredStars = 15L)
        assertEquals(TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS, starsLow.kind)

        val verification = TelegramManager.classifyStarsPaymentError(TdApi.PaymentResult(false, "https://example.com/verify"), requiredStars = 25L)
        assertEquals(TelegramManager.StarsPaymentErrorKind.VERIFICATION_REQUIRED, verification.kind)

        val generic = TelegramManager.classifyStarsPaymentError(TdApi.Error(500, "INTERNAL_SERVER_ERROR"), requiredStars = 25L)
        assertEquals(TelegramManager.StarsPaymentErrorKind.GENERIC, generic.kind)
    }

    @Test fun insufficientStarsFailurePreservesQuoteForRetry() {
        paymentResponse = TdApi.Error(400, "BALANCE_TOO_LOW")
        var quote: TelegramManager.PaidMediaQuote? = null
        manager.quotePaidMedia(10, 20) { result, _ -> quote = result }

        var firstResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchasePaidMediaWithResult(quote!!) { firstResult = it }
        val failure = firstResult as TelegramManager.StarsPurchaseResult.Failure
        assertEquals(TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS, failure.kind)
        assertEquals(25L, failure.requiredStars)

        // After user tops up Stars, retrying with the preserved quote succeeds.
        paymentResponse = TdApi.PaymentResult(true, "")
        var retryResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchasePaidMediaWithResult(quote!!) { retryResult = it }
        assertTrue(retryResult is TelegramManager.StarsPurchaseResult.Success)
        assertEquals(2, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
    }

    @Test fun preservedPaidMediaQuoteExpiresAfterFiveMinutes() {
        var nowMs = 10_000L
        manager.elapsedRealtimeMs = { nowMs }
        paymentResponse = TdApi.Error(400, "BALANCE_TOO_LOW")
        var quote: TelegramManager.PaidMediaQuote? = null
        manager.quotePaidMedia(10, 20) { result, _ -> quote = result }

        var firstResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchasePaidMediaWithResult(quote!!) { firstResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS,
            (firstResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )

        nowMs += com.teleflip.app.model.InvoicePaymentPolicy.QUOTE_TTL_MS + 1L
        paymentResponse = TdApi.PaymentResult(true, "")
        var expiredResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchasePaidMediaWithResult(quote!!) { expiredResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.QUOTE_EXPIRED,
            (expiredResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )
        assertEquals(1, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
    }

    @Test fun openPremiumBotChatResolvesOfficialBotUsername() {
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        val botRequests = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            botRequests.add(request)
            when (request) {
                is TdApi.SearchPublicChat -> {
                    val botChat =
                        TdApi.Chat().apply {
                            id = 5314653481L
                            title = "Premium Bot"
                            type = TdApi.ChatTypePrivate(5314653481L)
                        }
                    handler.onResult(botChat)
                }
            }
            null
        }.`when`(client).send(any(), any())

        var resolvedChat: com.teleflip.app.model.ChatModel? = null
        var resolvedError: String? = null
        manager.openPremiumBotChat { chat, error ->
            resolvedChat = chat
            resolvedError = error
        }

        val search = botRequests.filterIsInstance<TdApi.SearchPublicChat>().single()
        assertEquals(TelegramManager.PREMIUM_BOT_USERNAME, search.username)
        assertEquals(5314653481L, resolvedChat?.id)
        assertEquals("Premium Bot", resolvedChat?.title)
        assertEquals(null, resolvedError)
    }

    @Test fun openPremiumBotChatPropagatesErrors() {
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Error(400, "USERNAME_NOT_OCCUPIED"))
            null
        }.`when`(client).send(any(), any())

        var resolvedChat: com.teleflip.app.model.ChatModel? = null
        var resolvedError: String? = null
        manager.openPremiumBotChat { chat, error ->
            resolvedChat = chat
            resolvedError = error
        }

        assertEquals(null, resolvedChat)
        assertEquals("USERNAME_NOT_OCCUPIED", resolvedError)
    }
}
