package com.teleflip.app.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.StarSubscriptionPolicy
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class TelegramStarSubscriptionCheckoutTest {
    private lateinit var manager: TelegramManager
    private val requests = mutableListOf<TdApi.Function<*>>()
    private var nowMs = 1_000_000L
    private var formResponse: TdApi.Object =
        TdApi.PaymentForm(
            555L,
            TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(2_592_000, 100)),
            0L,
            null,
        )
    private var paymentResponse: TdApi.Object = TdApi.PaymentResult(true, "")

    @Before
    fun setUp() {
        manager = TelegramManager(ApplicationProvider.getApplicationContext<Context>())
        manager.subscriptionQuoteClock = { nowMs }
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(request)
            when (request) {
                is TdApi.GetPaymentForm -> handler.onResult(formResponse)
                is TdApi.SendPaymentForm -> handler.onResult(paymentResponse)
            }
            null
        }.`when`(client).send(any(), any())
    }

    @Test
    fun quoteAndPurchaseUsesTelegramJoinChatInvoiceAndPaysOnlyOnce() {
        var quote: TelegramManager.SubscriptionInviteQuote? = null
        manager.quoteSubscriptionInvite("https://t.me/+paid123") { result, error ->
            quote = result
            assertEquals(null, error)
        }
        assertNotNull(quote)
        assertEquals(100L, quote?.stars)
        assertEquals(2_592_000, quote?.periodSeconds)
        assertTrue(requests.none { it is TdApi.SendPaymentForm })

        val formReq = requests.filterIsInstance<TdApi.GetPaymentForm>().single()
        val formInvoice = formReq.inputInvoice as TdApi.InputInvoiceTelegram
        val formPurpose = formInvoice.purpose as TdApi.TelegramPaymentPurposeJoinChat
        assertEquals("https://t.me/+paid123", formPurpose.inviteLink)

        var firstPaid = false
        manager.purchaseSubscriptionInvite(quote!!) { paid, error ->
            firstPaid = paid
            assertEquals(null, error)
        }
        assertTrue(firstPaid)

        var secondPaid = true
        var secondError: String? = null
        manager.purchaseSubscriptionInvite(quote!!) { paid, error ->
            secondPaid = paid
            secondError = error
        }
        assertFalse(secondPaid)
        assertTrue(secondError.orEmpty().contains("expired", ignoreCase = true))

        val payment = requests.filterIsInstance<TdApi.SendPaymentForm>().single()
        assertEquals(555L, payment.paymentFormId)
        val payInvoice = payment.inputInvoice as TdApi.InputInvoiceTelegram
        val payPurpose = payInvoice.purpose as TdApi.TelegramPaymentPurposeJoinChat
        assertEquals("https://t.me/+paid123", payPurpose.inviteLink)
    }

    @Test
    fun quoteExpiresAfterFiveMinutesWithoutSendingPayment() {
        var quote: TelegramManager.SubscriptionInviteQuote? = null
        manager.quoteSubscriptionInvite("https://t.me/+expire123") { result, _ -> quote = result }
        assertNotNull(quote)

        nowMs += StarSubscriptionPolicy.QUOTE_EXPIRY_MS + 1L

        var paid = true
        var errorMessage: String? = null
        manager.purchaseSubscriptionInvite(quote!!) { result, error ->
            paid = result
            errorMessage = error
        }
        assertFalse(paid)
        assertTrue(errorMessage.orEmpty().contains("expired", ignoreCase = true))
        assertTrue(requests.none { it is TdApi.SendPaymentForm })
    }

    @Test
    fun insufficientStarsPreservesSubscriptionQuoteForRetryAndExpiresAfterTtl() {
        paymentResponse = TdApi.Error(400, "BALANCE_TOO_LOW")
        var quote: TelegramManager.SubscriptionInviteQuote? = null
        manager.quoteSubscriptionInvite("https://t.me/+retry123") { result, _ -> quote = result }
        assertNotNull(quote)

        var firstResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseSubscriptionInviteWithResult(quote!!) { firstResult = it }
        val failure = firstResult as TelegramManager.StarsPurchaseResult.Failure
        assertEquals(TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS, failure.kind)
        assertEquals(100L, failure.requiredStars)
        assertTrue(failure.message.contains("Insufficient Telegram Stars"))

        // Retrying within TTL succeeds with the preserved quote.
        paymentResponse = TdApi.PaymentResult(true, "")
        var retryResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseSubscriptionInviteWithResult(quote!!) { retryResult = it }
        assertTrue(retryResult is TelegramManager.StarsPurchaseResult.Success)
        assertEquals(2, requests.filterIsInstance<TdApi.SendPaymentForm>().size)

        // A preserved quote that ages past the 5-minute TTL returns QUOTE_EXPIRED and is cleaned up.
        paymentResponse = TdApi.Error(400, "NOT_ENOUGH_STARS")
        var secondQuote: TelegramManager.SubscriptionInviteQuote? = null
        manager.quoteSubscriptionInvite("https://t.me/+retry123") { result, _ -> secondQuote = result }
        var lowResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseSubscriptionInviteWithResult(secondQuote!!) { lowResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS,
            (lowResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )

        nowMs += StarSubscriptionPolicy.QUOTE_EXPIRY_MS + 1L
        var expiredResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseSubscriptionInviteWithResult(secondQuote!!) { expiredResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.QUOTE_EXPIRED,
            (expiredResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )
        assertEquals(3, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
    }

    @Test
    fun lowBalanceOrUnconfirmedResultNeverReportsSuccess() {
        val responses =
            listOf(
                TdApi.Error(400, "BALANCE_TOO_LOW"),
                TdApi.PaymentResult(false, "https://example.com/verify"),
            )
        for (response in responses) {
            paymentResponse = response
            manager.quoteSubscriptionInvite("https://t.me/+fail123") { quote, _ ->
                manager.purchaseSubscriptionInvite(quote!!) { paid, error ->
                    assertFalse(paid)
                    assertFalse(error.isNullOrBlank())
                }
            }
        }
    }
}
