package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager.InvoiceQuote
import com.teleflip.app.telegram.TelegramManager.PaidMediaQuote
import com.teleflip.app.telegram.TelegramManager.PaymentReceiptSummary
import com.teleflip.app.telegram.TelegramManager.StarsPaymentErrorKind
import com.teleflip.app.telegram.TelegramManager.StarsPurchaseResult
import com.teleflip.app.telegram.TelegramManager.SubscriptionInviteQuote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Stars payments subsystem: paid-media, invoice and
 * subscription-invite quote/purchase, payment receipts and
 * paid-media unlock. Extracted verbatim from TelegramManager
 * (CODE-01 slice 114); TelegramManager keeps delegating stubs
 * with the original signatures. The nested quote/result types
 * and the test-set clocks stay in TelegramManager (UI and
 * tests reference/assign them there) and arrive as imports /
 * re-reading lambda seams; tdClient, the user cache, the
 * messages state flow and the chat/message helpers arrive as
 * provider/shared-state/lambda seams.
 */
@Suppress("LongParameterList")
class PaymentsFlow(
    private val tdClient: () -> Client?,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val elapsedRealtimeMs: () -> Long,
    private val subscriptionQuoteClock: () -> Long,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val cacheCreatedChat: (TdApi.Chat) -> ChatModel,
    private val toMessageModel: (TdApi.Message) -> MessageModel,
    private val handleMessageContentUpdated: (Long, Long, TdApi.MessageContent?) -> Unit,
    private val extractIsPaidMediaLocked: (TdApi.MessageContent?) -> Boolean,
) {
    private val paidMediaQuotes = java.util.concurrent.ConcurrentHashMap<String, PaidMediaQuote>()
    private val invoiceQuotes = java.util.concurrent.ConcurrentHashMap<String, InvoiceQuote.Stars>()

    fun quotePaidMedia(
        chatId: Long,
        messageId: Long,
        callback: (PaidMediaQuote?, String?) -> Unit,
    ) {
        val client =
            tdClient() ?: run {
                callback(null, TelegramCallbackErrors.notInitialized("PaymentsFlow"))
                return
            }
        client.send(TdApi.GetPaymentForm(TdApi.InputInvoiceMessage(chatId, messageId), null)) { result ->
            val form = result as? TdApi.PaymentForm
            val stars = (form?.type as? TdApi.PaymentFormTypeStars)?.starCount
            if (form != null && stars != null && stars > 0) {
                val now = elapsedRealtimeMs()
                paidMediaQuotes.entries.removeAll { now - it.value.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS }
                val quote = PaidMediaQuote(java.util.UUID.randomUUID().toString(), chatId, messageId, stars, form.id, now)
                paidMediaQuotes[quote.token] = quote
                callback(quote, null)
            } else {
                callback(null, (result as? TdApi.Error)?.message ?: "This media has no supported Stars payment form")
            }
        }
    }

    fun purchasePaidMedia(
        quote: PaidMediaQuote,
        callback: (Boolean, String?) -> Unit,
    ) {
        purchasePaidMediaWithResult(quote) { result ->
            when (result) {
                is StarsPurchaseResult.Success -> callback(true, null)
                is StarsPurchaseResult.Failure -> callback(false, result.message)
            }
        }
    }

    fun purchasePaidMediaWithResult(
        quote: PaidMediaQuote,
        callback: (StarsPurchaseResult) -> Unit,
    ) {
        val client =
            tdClient() ?: run {
                callback(
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.NOT_INITIALIZED,
                        message = TelegramCallbackErrors.notInitialized("PaymentsFlow"),
                        requiredStars = quote.stars,
                    ),
                )
                return
            }
        if (!paidMediaQuotes.remove(quote.token, quote) || elapsedRealtimeMs() - quote.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS) {
            callback(
                StarsPurchaseResult.Failure(
                    kind = StarsPaymentErrorKind.QUOTE_EXPIRED,
                    message = "Payment confirmation expired. Please check the price again.",
                    requiredStars = quote.stars,
                ),
            )
            return
        }
        paidMediaQuotes.entries.removeAll { it.value.chatId == quote.chatId && it.value.messageId == quote.messageId }
        // Consuming the form prevents repeated taps from sending the same payment twice.
        client.send(TdApi.SendPaymentForm(TdApi.InputInvoiceMessage(quote.chatId, quote.messageId), quote.formId, "", "", null, 0L)) { result ->
            if (result is TdApi.PaymentResult && result.success) {
                unlockPaidMedia(quote.chatId, quote.messageId)
                callback(StarsPurchaseResult.Success)
            } else {
                val failure = classifyStarsPaymentError(result, quote.stars)
                if (failure.kind == StarsPaymentErrorKind.INSUFFICIENT_STARS &&
                    elapsedRealtimeMs() - quote.createdAt <= InvoicePaymentPolicy.QUOTE_TTL_MS
                ) {
                    // Preserve the active quote when balance is too low so the user can retry after topping up.
                    paidMediaQuotes[quote.token] = quote
                }
                callback(failure)
            }
        }
    }

    fun openPremiumBotChat(onResult: (ChatModel?, String?) -> Unit) {
        val client =
            tdClient() ?: run {
                onResult(null, TelegramCallbackErrors.notInitialized("PaymentsFlow"))
                return
            }
        client.send(TdApi.SearchPublicChat(TelegramManager.PREMIUM_BOT_USERNAME)) { result ->
            when (result) {
                is TdApi.Chat -> onResult(cacheCreatedChat(result), null)
                is TdApi.Error -> onResult(null, result.message.ifBlank { "Could not open @${TelegramManager.PREMIUM_BOT_USERNAME}" })
                else -> onResult(null, "Could not open @${TelegramManager.PREMIUM_BOT_USERNAME}")
            }
        }
    }

    fun quoteInvoice(
        chatId: Long,
        messageId: Long,
        callback: (InvoiceQuote?, String?) -> Unit,
    ) {
        quoteInputInvoice(
            inputInvoice = TdApi.InputInvoiceMessage(chatId, messageId),
            chatId = chatId,
            messageId = messageId,
            invoiceSlug = "",
            callback = callback,
        )
    }

    fun quoteInvoiceByName(
        slug: String,
        callback: (InvoiceQuote?, String?) -> Unit,
    ) {
        val normalized = slug.trim()
        if (normalized.isEmpty()) {
            callback(null, "Invalid invoice slug")
            return
        }
        quoteInputInvoice(
            inputInvoice = TdApi.InputInvoiceName(normalized),
            chatId = 0L,
            messageId = 0L,
            invoiceSlug = normalized,
            callback = callback,
        )
    }

    private fun quoteInputInvoice(
        inputInvoice: TdApi.InputInvoice,
        chatId: Long,
        messageId: Long,
        invoiceSlug: String,
        callback: (InvoiceQuote?, String?) -> Unit,
    ) {
        val client =
            tdClient() ?: run {
                callback(null, TelegramCallbackErrors.notInitialized("PaymentsFlow"))
                return
            }
        client.send(TdApi.GetPaymentForm(inputInvoice, null)) { result ->
            val form = result as? TdApi.PaymentForm
            if (form == null) {
                callback(null, (result as? TdApi.Error)?.message ?: "Unable to load payment form")
                return@send
            }
            when (val formType = form.type) {
                is TdApi.PaymentFormTypeStars -> {
                    if (formType.starCount <= 0L) {
                        callback(null, "Invalid Stars price returned by server")
                        return@send
                    }
                    callback(cacheStarsInvoiceQuote(chatId, messageId, form, formType.starCount, invoiceSlug = invoiceSlug), null)
                }
                is TdApi.PaymentFormTypeRegular -> {
                    callback(buildUnsupportedInvoiceQuote(chatId, messageId, form, formType, invoiceSlug), null)
                }
                is TdApi.PaymentFormTypeStarSubscription -> {
                    val pricing = formType.pricing
                    if (pricing == null || pricing.starCount <= 0L) {
                        callback(null, "Invalid Stars price returned by server")
                        return@send
                    }
                    val periodSeconds =
                        pricing.period.takeIf { it > 0 }
                            ?: com.teleflip.app.model.StarSubscriptionPolicy.DEFAULT_PERIOD_SECONDS
                    callback(cacheStarsInvoiceQuote(chatId, messageId, form, pricing.starCount, periodSeconds, invoiceSlug), null)
                }
                else -> callback(null, "Unsupported payment form type")
            }
        }
    }

    private fun buildUnsupportedInvoiceQuote(
        chatId: Long,
        messageId: Long,
        form: TdApi.PaymentForm,
        formType: TdApi.PaymentFormTypeRegular,
        invoiceSlug: String = "",
    ): InvoiceQuote.Unsupported {
        val invoice = formType.invoice
        val parts =
            invoice?.priceParts?.map {
                InvoicePaymentPolicy.PricePart(it.label.orEmpty(), it.amount)
            }.orEmpty()
        val details =
            InvoicePaymentPolicy.UnsupportedCheckout(
                title = form.productInfo?.title.orEmpty(),
                description = form.productInfo?.description?.text.orEmpty(),
                currency = invoice?.currency.orEmpty(),
                totalAmount = parts.sumOf { it.amount },
                priceParts = parts,
                isTest = invoice?.isTest ?: false,
                subscriptionPeriodSeconds = invoice?.subscriptionPeriod ?: 0,
            )
        return InvoiceQuote.Unsupported(chatId, messageId, details, invoiceSlug)
    }

    private fun cacheStarsInvoiceQuote(
        chatId: Long,
        messageId: Long,
        form: TdApi.PaymentForm,
        stars: Long,
        subscriptionPeriodSeconds: Int = 0,
        invoiceSlug: String = "",
    ): InvoiceQuote.Stars {
        val now = elapsedRealtimeMs()
        invoiceQuotes.entries.removeAll { now - it.value.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS }
        val quote =
            InvoiceQuote.Stars(
                token = java.util.UUID.randomUUID().toString(),
                chatId = chatId,
                messageId = messageId,
                formId = form.id,
                stars = stars,
                title = form.productInfo?.title.orEmpty(),
                description = form.productInfo?.description?.text.orEmpty(),
                sellerBotUserId = form.sellerBotUserId,
                createdAt = now,
                subscriptionPeriodSeconds = subscriptionPeriodSeconds,
                invoiceSlug = invoiceSlug,
            )
        invoiceQuotes[quote.token] = quote
        return quote
    }

    fun purchaseInvoice(
        quote: InvoiceQuote.Stars,
        callback: (Boolean, String?) -> Unit,
    ) {
        purchaseInvoiceWithResult(quote) { result ->
            when (result) {
                is StarsPurchaseResult.Success -> callback(true, null)
                is StarsPurchaseResult.Failure -> callback(false, result.message)
            }
        }
    }

    fun purchaseInvoiceWithResult(
        quote: InvoiceQuote.Stars,
        callback: (StarsPurchaseResult) -> Unit,
    ) {
        val client =
            tdClient() ?: run {
                callback(
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.NOT_INITIALIZED,
                        message = TelegramCallbackErrors.notInitialized("PaymentsFlow"),
                        requiredStars = quote.stars,
                    ),
                )
                return
            }
        val expired = elapsedRealtimeMs() - quote.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS
        if (!invoiceQuotes.remove(quote.token, quote) || expired) {
            callback(
                StarsPurchaseResult.Failure(
                    kind = StarsPaymentErrorKind.QUOTE_EXPIRED,
                    message = "Payment confirmation expired. Please check the price again.",
                    requiredStars = quote.stars,
                ),
            )
            return
        }
        val inputInvoice: TdApi.InputInvoice =
            if (quote.invoiceSlug.isNotEmpty()) {
                invoiceQuotes.entries.removeAll { it.value.invoiceSlug == quote.invoiceSlug }
                TdApi.InputInvoiceName(quote.invoiceSlug)
            } else {
                invoiceQuotes.entries.removeAll { it.value.chatId == quote.chatId && it.value.messageId == quote.messageId }
                TdApi.InputInvoiceMessage(quote.chatId, quote.messageId)
            }
        client.send(TdApi.SendPaymentForm(inputInvoice, quote.formId, "", "", null, 0L)) { result ->
            if (result is TdApi.PaymentResult && result.success) {
                if (quote.invoiceSlug.isEmpty()) {
                    refreshInvoiceMessage(quote.chatId, quote.messageId)
                }
                callback(StarsPurchaseResult.Success)
            } else {
                val failure = classifyStarsPaymentError(result, quote.stars, InvoicePaymentPolicy::paymentFailureMessage)
                if (failure.kind == StarsPaymentErrorKind.INSUFFICIENT_STARS &&
                    elapsedRealtimeMs() - quote.createdAt <= InvoicePaymentPolicy.QUOTE_TTL_MS
                ) {
                    invoiceQuotes[quote.token] = quote
                }
                callback(failure)
            }
        }
    }

    fun refreshInvoiceMessage(
        chatId: Long,
        messageId: Long,
        callback: ((MessageModel?) -> Unit)? = null,
    ) {
        val client =
            tdClient() ?: run {
                callback?.invoke(null)
                return
            }
        client.send(TdApi.GetMessage(chatId, messageId)) { result ->
            val msg = result as? TdApi.Message
            val content = msg?.content
            if (msg != null && content != null) {
                handleMessageContentUpdated(chatId, messageId, content)
                val receiptMessageId = (content as? TdApi.MessageInvoice)?.receiptMessageId ?: 0L
                if (receiptMessageId != 0L) {
                    fetchAndCacheReceiptMessage(chatId, receiptMessageId)
                }
                val updated = messages.value[chatId]?.find { it.id == messageId } ?: toMessageModel(msg)
                callback?.invoke(updated)
            } else {
                callback?.invoke(null)
            }
        }
    }

    private fun fetchAndCacheReceiptMessage(
        chatId: Long,
        receiptMessageId: Long,
    ) {
        val client = tdClient() ?: return
        client.send(TdApi.GetMessage(chatId, receiptMessageId)) { result ->
            val receiptMsg = result as? TdApi.Message ?: return@send
            val receiptModel = toMessageModel(receiptMsg)
            messages.update { current ->
                val list = current[chatId].orEmpty()
                if (list.any { it.id == receiptModel.id }) {
                    current + (chatId to list.map { if (it.id == receiptModel.id) receiptModel else it })
                } else {
                    current + (chatId to (list + receiptModel))
                }
            }
        }
    }

    fun loadPaymentReceipt(
        chatId: Long,
        messageId: Long,
        fallbackTitle: String = "",
        fallbackSeller: String = "",
        callback: (PaymentReceiptSummary?, String?) -> Unit,
    ) {
        val client =
            tdClient() ?: run {
                callback(null, TelegramCallbackErrors.notInitialized("PaymentsFlow"))
                return
            }
        client.send(TdApi.GetPaymentReceipt(chatId, messageId)) { result ->
            val receipt = result as? TdApi.PaymentReceipt
            if (receipt == null) {
                callback(null, (result as? TdApi.Error)?.message ?: "Unable to load payment receipt")
                return@send
            }
            resolveSellerName(receipt.sellerBotUserId, fallbackSeller) { sellerName ->
                callback(buildPaymentReceiptSummary(receipt, fallbackTitle, sellerName), null)
            }
        }
    }

    private fun resolveSellerName(
        sellerBotUserId: Long,
        fallbackSeller: String,
        callback: (String) -> Unit,
    ) {
        val cached = userCache[sellerBotUserId]
        if (cached != null) {
            val fullName = "${cached.firstName} ${cached.lastName.orEmpty()}".trim()
            callback(fullName.ifBlank { fallbackSeller.ifBlank { "Bot #$sellerBotUserId" } })
            return
        }
        val client = tdClient()
        if (client == null || sellerBotUserId <= 0L) {
            callback(fallbackSeller.ifBlank { "Telegram Bot" })
            return
        }
        client.send(TdApi.GetUser(sellerBotUserId)) { userObj ->
            val user = userObj as? TdApi.User
            if (user != null) {
                userCache[user.id] = user
                val fullName = "${user.firstName} ${user.lastName.orEmpty()}".trim()
                callback(fullName.ifBlank { fallbackSeller.ifBlank { "Bot #$sellerBotUserId" } })
            } else {
                callback(fallbackSeller.ifBlank { "Bot #$sellerBotUserId" })
            }
        }
    }

    private fun buildPaymentReceiptSummary(
        receipt: TdApi.PaymentReceipt,
        fallbackTitle: String,
        sellerName: String,
    ): PaymentReceiptSummary {
        val title = receipt.productInfo?.title.orEmpty().ifBlank { fallbackTitle }
        val amountText: String
        var transactionId = ""
        var credentialsTitle = ""
        when (val receiptType = receipt.type) {
            is TdApi.PaymentReceiptTypeStars -> {
                amountText = InvoicePaymentPolicy.formatAmount(InvoicePaymentPolicy.STARS_CURRENCY, receiptType.starCount)
                transactionId = receiptType.transactionId.orEmpty()
            }
            is TdApi.PaymentReceiptTypeRegular -> {
                val invoice = receiptType.invoice
                val total = (invoice?.priceParts?.sumOf { it.amount } ?: 0L) + receiptType.tipAmount
                amountText = InvoicePaymentPolicy.formatAmount(invoice?.currency.orEmpty(), total)
                credentialsTitle = receiptType.credentialsTitle.orEmpty()
            }
            else -> {
                amountText = "Paid"
            }
        }
        return PaymentReceiptSummary(
            InvoicePaymentPolicy.ReceiptDetails(
                title = title,
                sellerName = sellerName,
                dateSeconds = receipt.date,
                amountText = amountText,
                transactionId = transactionId,
                credentialsTitle = credentialsTitle,
            ),
        )
    }

    private val subscriptionInviteQuotes = java.util.concurrent.ConcurrentHashMap<String, SubscriptionInviteQuote>()

    fun clearPaidMediaQuotes() {
        paidMediaQuotes.clear()
    }

    fun quoteSubscriptionInvite(
        inviteLink: String,
        callback: (SubscriptionInviteQuote?, String?) -> Unit,
    ) {
        val client =
            tdClient() ?: run {
                callback(null, TelegramCallbackErrors.notInitialized("PaymentsFlow"))
                return
            }
        val normalizedLink = inviteLink.trim()
        if (normalizedLink.isEmpty()) {
            callback(null, "Invalid invite link")
            return
        }
        val invoice = TdApi.InputInvoiceTelegram(TdApi.TelegramPaymentPurposeJoinChat(normalizedLink))
        client.send(TdApi.GetPaymentForm(invoice, null)) { result ->
            val form = result as? TdApi.PaymentForm
            val starSubscription = form?.type as? TdApi.PaymentFormTypeStarSubscription
            val starPayment = form?.type as? TdApi.PaymentFormTypeStars
            val stars = starSubscription?.pricing?.starCount ?: starPayment?.starCount
            val period =
                starSubscription?.pricing?.period?.takeIf { it > 0 }
                    ?: com.teleflip.app.model.StarSubscriptionPolicy.DEFAULT_PERIOD_SECONDS
            if (form != null && stars != null && stars > 0) {
                val now = subscriptionQuoteClock()
                val expiry = com.teleflip.app.model.StarSubscriptionPolicy.QUOTE_EXPIRY_MS
                subscriptionInviteQuotes.entries.removeAll { now - it.value.createdAt > expiry }
                val quote =
                    SubscriptionInviteQuote(
                        token = java.util.UUID.randomUUID().toString(),
                        inviteLink = normalizedLink,
                        stars = stars,
                        periodSeconds = period,
                        formId = form.id,
                        createdAt = now,
                    )
                subscriptionInviteQuotes[quote.token] = quote
                callback(quote, null)
            } else {
                callback(
                    null,
                    com.teleflip.app.model.StarSubscriptionPolicy.plainCheckoutError(
                        (result as? TdApi.Error)?.message
                            ?: "This invite has no supported Stars subscription payment form",
                    ),
                )
            }
        }
    }

    fun purchaseSubscriptionInvite(
        quote: SubscriptionInviteQuote,
        callback: (Boolean, String?) -> Unit,
    ) {
        purchaseSubscriptionInviteWithResult(quote) { result ->
            when (result) {
                is StarsPurchaseResult.Success -> callback(true, null)
                is StarsPurchaseResult.Failure -> callback(false, result.message)
            }
        }
    }

    fun purchaseSubscriptionInviteWithResult(
        quote: SubscriptionInviteQuote,
        callback: (StarsPurchaseResult) -> Unit,
    ) {
        val client =
            tdClient() ?: run {
                callback(
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.NOT_INITIALIZED,
                        message = TelegramCallbackErrors.notInitialized("PaymentsFlow"),
                        requiredStars = quote.stars,
                    ),
                )
                return
            }
        val now = subscriptionQuoteClock()
        val expiry = com.teleflip.app.model.StarSubscriptionPolicy.QUOTE_EXPIRY_MS
        if (!subscriptionInviteQuotes.remove(quote.token, quote) || now - quote.createdAt > expiry) {
            callback(
                StarsPurchaseResult.Failure(
                    kind = StarsPaymentErrorKind.QUOTE_EXPIRED,
                    message = "Payment confirmation expired. Please check the price again.",
                    requiredStars = quote.stars,
                ),
            )
            return
        }
        subscriptionInviteQuotes.entries.removeAll { it.value.inviteLink == quote.inviteLink }
        val invoice = TdApi.InputInvoiceTelegram(TdApi.TelegramPaymentPurposeJoinChat(quote.inviteLink))
        client.send(TdApi.SendPaymentForm(invoice, quote.formId, "", "", null, 0L)) { result ->
            if (result is TdApi.PaymentResult && result.success) {
                callback(StarsPurchaseResult.Success)
            } else {
                val failure =
                    classifyStarsPaymentError(result, quote.stars) { rawError, _ ->
                        com.teleflip.app.model.StarSubscriptionPolicy.plainCheckoutError(rawError)
                    }
                if (failure.kind == StarsPaymentErrorKind.INSUFFICIENT_STARS &&
                    subscriptionQuoteClock() - quote.createdAt <= expiry
                ) {
                    subscriptionInviteQuotes[quote.token] = quote
                }
                callback(failure)
            }
        }
    }

    fun unlockPaidMedia(
        chatId: Long,
        messageId: Long,
        callback: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            callback?.invoke(false)
            return
        }
        client.send(TdApi.GetMessage(chatId, messageId)) { result ->
            val content = (result as? TdApi.Message)?.content as? TdApi.MessagePaidMedia
            val available = content != null && !extractIsPaidMediaLocked(content)
            if (content != null) handleMessageContentUpdated(chatId, messageId, content)
            callback?.invoke(available)
        }
    }

    companion object {
        fun classifyStarsPaymentError(
            result: TdApi.Object?,
            requiredStars: Long = 0L,
            messageFormatter: ((rawError: String?, verificationUrl: String?) -> String)? = null,
        ): StarsPurchaseResult.Failure {
            val defaultMessage = "Payment was not completed. Check your Stars balance and try again."
            return when (result) {
                is TdApi.Error -> {
                    val rawMessage = result.message.orEmpty()
                    val kind =
                        if (com.teleflip.app.model.StarsPaymentErrorMatcher.isInsufficientStarsError(rawMessage)) {
                            StarsPaymentErrorKind.INSUFFICIENT_STARS
                        } else {
                            StarsPaymentErrorKind.GENERIC
                        }
                    StarsPurchaseResult.Failure(
                        kind = kind,
                        message = messageFormatter?.invoke(rawMessage, null) ?: rawMessage.ifBlank { defaultMessage },
                        requiredStars = requiredStars,
                        code = result.code,
                    )
                }
                is TdApi.PaymentResult -> {
                    val verificationUrl = result.verificationUrl.orEmpty()
                    val kind =
                        if (verificationUrl.isNotBlank()) {
                            StarsPaymentErrorKind.VERIFICATION_REQUIRED
                        } else {
                            StarsPaymentErrorKind.GENERIC
                        }
                    StarsPurchaseResult.Failure(
                        kind = kind,
                        message = messageFormatter?.invoke(null, verificationUrl) ?: defaultMessage,
                        requiredStars = requiredStars,
                    )
                }
                else ->
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.GENERIC,
                        message = messageFormatter?.invoke(null, null) ?: defaultMessage,
                        requiredStars = requiredStars,
                    )
            }
        }
    }
}
