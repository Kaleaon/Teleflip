package com.teleflip.app.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.MediaType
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class TelegramInvoiceCheckoutTest {
    private lateinit var manager: TelegramManager
    private lateinit var context: Context
    private val requests = mutableListOf<TdApi.Function<*>>()
    private var nowMs = 1_000L
    private var paymentFormResponse: TdApi.Object =
        TdApi.PaymentForm(
            555L,
            TdApi.PaymentFormTypeStars(40L),
            777L,
            TdApi.ProductInfo("Digital Pass", TdApi.FormattedText("Unlock all themes", emptyArray()), null),
        )
    private var sendPaymentResponse: TdApi.Object = TdApi.PaymentResult(true, "")
    private var getMessageResponses = mutableMapOf<Long, TdApi.Object>()
    private var getReceiptResponse: TdApi.Object =
        TdApi.PaymentReceipt(
            TdApi.ProductInfo("Digital Pass", TdApi.FormattedText("Unlock all themes", emptyArray()), null),
            1_700_000_000,
            777L,
            TdApi.PaymentReceiptTypeStars(40L, "tx_abc_123"),
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        manager = TelegramManager(context)
        manager.elapsedRealtimeMs = { nowMs }
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(request)
            when (request) {
                is TdApi.GetPaymentForm -> handler.onResult(paymentFormResponse)
                is TdApi.SendPaymentForm -> handler.onResult(sendPaymentResponse)
                is TdApi.GetMessage -> handler.onResult(getMessageResponses[request.messageId] ?: TdApi.Error(404, "Not found"))
                is TdApi.GetPaymentReceipt -> handler.onResult(getReceiptResponse)
                is TdApi.GetUser ->
                    handler.onResult(
                        TdApi.User().apply {
                            id = request.userId
                            firstName = "ShopBot"
                            lastName = ""
                        },
                    )
            }
            null
        }.`when`(client).send(any(), any())
    }

    @Test
    fun invoiceAndReceiptMessagesMapFieldsPhotoAndPreviews() {
        val tempPhoto = File.createTempFile("invoice_prod", ".jpg", context.cacheDir).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val photoFile =
            TdApi.File().apply {
                id = 901
                local =
                    TdApi.LocalFile().apply {
                        path = tempPhoto.absolutePath
                        isDownloadingCompleted = true
                    }
            }
        val productPhoto = TdApi.Photo(false, null, arrayOf(TdApi.PhotoSize("m", photoFile, 200, 200, intArrayOf())))
        val invoiceContent =
            TdApi.MessageInvoice(
                TdApi.ProductInfo("Digital Pass", TdApi.FormattedText("Unlock all themes", emptyArray()), productPhoto),
                "XTR",
                40L,
                "start",
                true,
                false,
                0L,
                null,
                null,
            )
        val invoiceMsg =
            TdApi.Message().apply {
                id = 101L
                chatId = 10L
                date = 1_700_000_000
                content = invoiceContent
            }
        val receiptContent = TdApi.MessagePaymentSuccessful(10L, 101L, "XTR", 40L, 0, true, false, "Digital Pass")
        val receiptMsg =
            TdApi.Message().apply {
                id = 102L
                chatId = 10L
                date = 1_700_000_010
                content = receiptContent
            }

        manager.onResult(TdApi.UpdateNewMessage(invoiceMsg))
        manager.onResult(TdApi.UpdateNewMessage(receiptMsg))

        val messages = manager.messages.value[10L].orEmpty()
        val mappedInvoice = messages.find { it.id == 101L }
        assertNotNull(mappedInvoice)
        assertEquals(MediaType.INVOICE, mappedInvoice?.mediaType)
        assertEquals("Digital Pass", mappedInvoice?.invoiceTitle)
        assertEquals("Unlock all themes", mappedInvoice?.invoiceDescription)
        assertEquals("XTR", mappedInvoice?.invoiceCurrency)
        assertEquals(40L, mappedInvoice?.invoiceTotalAmount)
        assertTrue(mappedInvoice?.invoiceIsTest == true)
        assertEquals(901, mappedInvoice?.mediaFileId)
        assertEquals(tempPhoto.absolutePath, mappedInvoice?.mediaFilePath)
        assertTrue(mappedInvoice?.text?.contains("Digital Pass") == true)
        assertTrue(mappedInvoice?.text?.contains("40 Stars") == true)

        val mappedReceipt = messages.find { it.id == 102L }
        assertNotNull(mappedReceipt)
        assertEquals(MediaType.PAYMENT_RECEIPT, mappedReceipt?.mediaType)
        assertEquals("Digital Pass", mappedReceipt?.invoiceTitle)
        assertTrue(mappedReceipt?.paymentReceiptIsRecurring == true)
        assertTrue(mappedReceipt?.text?.contains("Digital Pass") == true)
        assertTrue(mappedReceipt?.text?.contains("40 Stars") == true)
        assertTrue(mappedReceipt?.text?.contains("Recurring payment") == true)
    }

    @Test
    fun starsInvoiceQuotePaysOnceRefreshesInvoiceAndCachesReceipt() {
        val unpaidInvoice =
            TdApi.Message().apply {
                id = 20L
                chatId = 10L
                date = 1_700_000_000
                content =
                    TdApi.MessageInvoice(
                        TdApi.ProductInfo("Digital Pass", TdApi.FormattedText("Unlock all themes", emptyArray()), null),
                        "XTR",
                        40L,
                        "",
                        false,
                        false,
                        0L,
                        null,
                        null,
                    )
            }
        manager.onResult(TdApi.UpdateNewMessage(unpaidInvoice))

        val paidInvoice =
            TdApi.Message().apply {
                id = 20L
                chatId = 10L
                date = 1_700_000_000
                content =
                    TdApi.MessageInvoice(
                        TdApi.ProductInfo("Digital Pass", TdApi.FormattedText("Unlock all themes", emptyArray()), null),
                        "XTR",
                        40L,
                        "",
                        false,
                        false,
                        21L,
                        null,
                        null,
                    )
            }
        val receiptMessage =
            TdApi.Message().apply {
                id = 21L
                chatId = 10L
                date = 1_700_000_005
                content = TdApi.MessagePaymentSuccessful(10L, 20L, "XTR", 40L, 0, false, false, "Digital Pass")
            }
        getMessageResponses[20L] = paidInvoice
        getMessageResponses[21L] = receiptMessage

        var quote: TelegramManager.InvoiceQuote? = null
        manager.quoteInvoice(10L, 20L) { q, err ->
            assertEquals(null, err)
            quote = q
        }
        val starsQuote = quote as TelegramManager.InvoiceQuote.Stars
        assertEquals(40L, starsQuote.stars)
        assertEquals(555L, starsQuote.formId)
        assertTrue(requests.none { it is TdApi.SendPaymentForm })

        var paid = false
        manager.purchaseInvoice(starsQuote) { ok, err ->
            assertEquals(null, err)
            paid = ok
        }
        assertTrue(paid)

        // Duplicate submission with the same quote token must be blocked.
        var duplicateResult = true
        var duplicateError: String? = null
        manager.purchaseInvoice(starsQuote) { ok, err ->
            duplicateResult = ok
            duplicateError = err
        }
        assertFalse(duplicateResult)
        assertTrue(!duplicateError.isNullOrBlank())
        assertEquals(1, requests.filterIsInstance<TdApi.SendPaymentForm>().size)

        // Invoice updated to paid and receipt cached in chat.
        val updatedMessages = manager.messages.value[10L].orEmpty()
        assertEquals(21L, updatedMessages.find { it.id == 20L }?.invoiceReceiptMessageId)
        assertNotNull(updatedMessages.find { it.id == 21L && it.mediaType == MediaType.PAYMENT_RECEIPT })
    }

    @Test
    fun invoiceQuoteTokenExpiresAfterFiveMinutes() {
        var quote: TelegramManager.InvoiceQuote.Stars? = null
        manager.quoteInvoice(10L, 20L) { q, _ -> quote = q as? TelegramManager.InvoiceQuote.Stars }
        assertNotNull(quote)

        nowMs += InvoicePaymentPolicy.QUOTE_TTL_MS + 1L
        var paid = true
        var error: String? = null
        manager.purchaseInvoice(quote!!) { ok, err ->
            paid = ok
            error = err
        }
        assertFalse(paid)
        assertTrue(error.orEmpty().contains("expired", ignoreCase = true))
        assertTrue(requests.none { it is TdApi.SendPaymentForm })
    }

    @Test
    fun serverErrorAndExternalVerificationNeverFabricateSuccess() {
        for (response in listOf(TdApi.Error(400, "BALANCE_TOO_LOW"), TdApi.PaymentResult(false, "https://pay.example/verify"))) {
            sendPaymentResponse = response
            manager.quoteInvoice(10L, 20L) { q, _ ->
                manager.purchaseInvoice(q as TelegramManager.InvoiceQuote.Stars) { paid, error ->
                    assertFalse(paid)
                    assertTrue(!error.isNullOrBlank())
                }
            }
        }
        assertTrue(requests.none { it is TdApi.GetMessage })
    }

    @Test
    fun fiatFormReturnsItemizedUnsupportedQuote() {
        val fiatInvoice =
            TdApi.Invoice().apply {
                currency = "USD"
                priceParts = arrayOf(TdApi.LabeledPricePart("Book", 1200L), TdApi.LabeledPricePart("Shipping", 300L))
                isTest = true
            }
        paymentFormResponse =
            TdApi.PaymentForm(
                888L,
                TdApi.PaymentFormTypeRegular(fiatInvoice, 0L, null, emptyArray(), null, emptyArray(), false, false),
                777L,
                TdApi.ProductInfo("Hardcover Book", TdApi.FormattedText("Signed copy", emptyArray()), null),
            )
        var fiatQuote: TelegramManager.InvoiceQuote? = null
        manager.quoteInvoice(10L, 30L) { q, _ -> fiatQuote = q }
        val unsupportedFiat = fiatQuote as TelegramManager.InvoiceQuote.Unsupported
        assertEquals("USD", unsupportedFiat.details.currency)
        assertEquals(1500L, unsupportedFiat.details.totalAmount)
        assertEquals(2, unsupportedFiat.details.priceParts.size)
        assertTrue(requests.none { it is TdApi.SendPaymentForm })
    }

    @Test
    fun starSubscriptionInvoiceQuotesPaysOnceRefreshesInvoiceAndCachesReceipt() {
        val unpaidInvoice =
            TdApi.Message().apply {
                id = 31L
                chatId = 10L
                date = 1_700_000_000
                content =
                    TdApi.MessageInvoice(
                        TdApi.ProductInfo("VIP Subscription", TdApi.FormattedText("Monthly access", emptyArray()), null),
                        "XTR",
                        100L,
                        "",
                        false,
                        false,
                        0L,
                        null,
                        null,
                    )
            }
        manager.onResult(TdApi.UpdateNewMessage(unpaidInvoice))

        val paidInvoice =
            TdApi.Message().apply {
                id = 31L
                chatId = 10L
                date = 1_700_000_000
                content =
                    TdApi.MessageInvoice(
                        TdApi.ProductInfo("VIP Subscription", TdApi.FormattedText("Monthly access", emptyArray()), null),
                        "XTR",
                        100L,
                        "",
                        false,
                        false,
                        32L,
                        null,
                        null,
                    )
            }
        val receiptMessage =
            TdApi.Message().apply {
                id = 32L
                chatId = 10L
                date = 1_700_000_005
                content = TdApi.MessagePaymentSuccessful(10L, 31L, "XTR", 100L, 0, true, true, "VIP Subscription")
            }
        getMessageResponses[31L] = paidInvoice
        getMessageResponses[32L] = receiptMessage
        paymentFormResponse =
            TdApi.PaymentForm(
                889L,
                TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(30 * 86_400, 100L)),
                777L,
                TdApi.ProductInfo("VIP Subscription", TdApi.FormattedText("Monthly access", emptyArray()), null),
            )

        var subQuote: TelegramManager.InvoiceQuote? = null
        manager.quoteInvoice(10L, 31L) { q, err ->
            assertEquals(null, err)
            subQuote = q
        }
        val starsQuote = subQuote as TelegramManager.InvoiceQuote.Stars
        assertEquals(100L, starsQuote.stars)
        assertEquals(889L, starsQuote.formId)
        assertEquals(30 * 86_400, starsQuote.subscriptionPeriodSeconds)

        var paid = false
        manager.purchaseInvoice(starsQuote) { ok, err ->
            assertEquals(null, err)
            paid = ok
        }
        assertTrue(paid)

        var duplicatePaid = true
        manager.purchaseInvoice(starsQuote) { ok, _ -> duplicatePaid = ok }
        assertFalse(duplicatePaid)
        assertEquals(1, requests.filterIsInstance<TdApi.SendPaymentForm>().size)

        val updatedMessages = manager.messages.value[10L].orEmpty()
        assertEquals(32L, updatedMessages.find { it.id == 31L }?.invoiceReceiptMessageId)
        assertNotNull(updatedMessages.find { it.id == 32L && it.mediaType == MediaType.PAYMENT_RECEIPT })
    }

    @Test
    fun starSubscriptionInvoiceDefaultsNonPositivePeriodAndRejectsInvalidPricing() {
        paymentFormResponse =
            TdApi.PaymentForm(
                890L,
                TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(0, 75L)),
                777L,
                TdApi.ProductInfo("VIP Bot", TdApi.FormattedText("", emptyArray()), null),
            )
        var defaultedQuote: TelegramManager.InvoiceQuote? = null
        manager.quoteInvoice(10L, 33L) { q, err ->
            assertEquals(null, err)
            defaultedQuote = q
        }
        val starsQuote = defaultedQuote as TelegramManager.InvoiceQuote.Stars
        assertEquals(75L, starsQuote.stars)
        assertEquals(StarSubscriptionPolicy.DEFAULT_PERIOD_SECONDS, starsQuote.subscriptionPeriodSeconds)

        for (invalidForm in listOf(
            TdApi.PaymentFormTypeStarSubscription(null),
            TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(30 * 86_400, 0L)),
            TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(30 * 86_400, -10L)),
        )) {
            paymentFormResponse =
                TdApi.PaymentForm(
                    891L,
                    invalidForm,
                    777L,
                    TdApi.ProductInfo("Broken Sub", TdApi.FormattedText("", emptyArray()), null),
                )
            var quote: TelegramManager.InvoiceQuote? = starsQuote
            var error: String? = null
            manager.quoteInvoice(10L, 34L) { q, err ->
                quote = q
                error = err
            }
            assertEquals(null, quote)
            assertTrue(!error.isNullOrBlank())
        }
        assertTrue(requests.none { it is TdApi.SendPaymentForm })
    }

    @Test
    fun starSubscriptionInvoiceExpiresAfterTtlAndPreservesQuoteOnInsufficientStars() {
        paymentFormResponse =
            TdApi.PaymentForm(
                892L,
                TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(7 * 86_400, 50L)),
                777L,
                TdApi.ProductInfo("Weekly Alerts", TdApi.FormattedText("", emptyArray()), null),
            )
        sendPaymentResponse = TdApi.Error(400, "INSUFFICIENT_STARS")

        var quote: TelegramManager.InvoiceQuote.Stars? = null
        manager.quoteInvoice(10L, 35L) { q, _ -> quote = q as? TelegramManager.InvoiceQuote.Stars }
        assertNotNull(quote)
        assertEquals(7 * 86_400, quote?.subscriptionPeriodSeconds)

        var lowResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(quote!!) { lowResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS,
            (lowResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )

        sendPaymentResponse = TdApi.PaymentResult(true, "")
        var retryResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(quote!!) { retryResult = it }
        assertTrue(retryResult is TelegramManager.StarsPurchaseResult.Success)
        assertEquals(2, requests.filterIsInstance<TdApi.SendPaymentForm>().size)

        var expiringQuote: TelegramManager.InvoiceQuote.Stars? = null
        manager.quoteInvoice(10L, 35L) { q, _ -> expiringQuote = q as? TelegramManager.InvoiceQuote.Stars }
        nowMs += InvoicePaymentPolicy.QUOTE_TTL_MS + 1L
        var expiredResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(expiringQuote!!) { expiredResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.QUOTE_EXPIRED,
            (expiredResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )
        assertEquals(2, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
    }

    @Test
    fun insufficientStarsPreservesInvoiceQuoteForRetryAndExpiresAfterTtl() {
        sendPaymentResponse = TdApi.Error(400, "BALANCE_TOO_LOW")
        var quote: TelegramManager.InvoiceQuote.Stars? = null
        manager.quoteInvoice(10L, 20L) { q, _ -> quote = q as? TelegramManager.InvoiceQuote.Stars }
        assertNotNull(quote)

        var firstResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(quote!!) { firstResult = it }
        val failure = firstResult as TelegramManager.StarsPurchaseResult.Failure
        assertEquals(TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS, failure.kind)
        assertEquals(40L, failure.requiredStars)
        assertTrue(failure.message.contains("Insufficient Telegram Stars"))

        // Retrying within TTL succeeds with the preserved quote.
        sendPaymentResponse = TdApi.PaymentResult(true, "")
        var retryResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(quote!!) { retryResult = it }
        assertTrue(retryResult is TelegramManager.StarsPurchaseResult.Success)
        assertEquals(2, requests.filterIsInstance<TdApi.SendPaymentForm>().size)

        // A preserved quote that ages past the 5-minute TTL returns QUOTE_EXPIRED and is cleaned up.
        sendPaymentResponse = TdApi.Error(400, "INSUFFICIENT_STARS")
        var secondQuote: TelegramManager.InvoiceQuote.Stars? = null
        manager.quoteInvoice(10L, 20L) { q, _ -> secondQuote = q as? TelegramManager.InvoiceQuote.Stars }
        var lowResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(secondQuote!!) { lowResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS,
            (lowResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )

        nowMs += InvoicePaymentPolicy.QUOTE_TTL_MS + 1L
        var expiredResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(secondQuote!!) { expiredResult = it }
        assertEquals(
            TelegramManager.StarsPaymentErrorKind.QUOTE_EXPIRED,
            (expiredResult as TelegramManager.StarsPurchaseResult.Failure).kind,
        )
        assertEquals(3, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
    }

    @Test
    fun loadPaymentReceiptResolvesSellerTitleDateAndAmount() {
        var summary: TelegramManager.PaymentReceiptSummary? = null
        manager.loadPaymentReceipt(10L, 21L) { result, error ->
            assertEquals(null, error)
            summary = result
        }
        assertNotNull(summary)
        assertEquals("Digital Pass", summary?.details?.title)
        assertEquals("ShopBot", summary?.details?.sellerName)
        assertEquals("⭐ 40 Stars (XTR)", summary?.details?.amountText)
        assertEquals("tx_abc_123", summary?.details?.transactionId)
    }

    @Test
    fun quoteInvoiceByNameAndPurchaseUsesInputInvoiceName() {
        var quoted: TelegramManager.InvoiceQuote.Stars? = null
        manager.quoteInvoiceByName("miniapp_slug_42") { q, err ->
            assertEquals(null, err)
            quoted = q as? TelegramManager.InvoiceQuote.Stars
        }
        assertNotNull(quoted)
        assertEquals("miniapp_slug_42", quoted?.invoiceSlug)
        val getForm = requests.filterIsInstance<TdApi.GetPaymentForm>().last()
        assertTrue(getForm.inputInvoice is TdApi.InputInvoiceName)
        assertEquals("miniapp_slug_42", (getForm.inputInvoice as TdApi.InputInvoiceName).name)

        var paidResult: TelegramManager.StarsPurchaseResult? = null
        manager.purchaseInvoiceWithResult(quoted!!) { paidResult = it }
        assertTrue(paidResult is TelegramManager.StarsPurchaseResult.Success)
        val sendForm = requests.filterIsInstance<TdApi.SendPaymentForm>().last()
        assertTrue(sendForm.inputInvoice is TdApi.InputInvoiceName)
        assertEquals("miniapp_slug_42", (sendForm.inputInvoice as TdApi.InputInvoiceName).name)
        assertTrue(requests.filterIsInstance<TdApi.GetMessage>().isEmpty())
    }
}
