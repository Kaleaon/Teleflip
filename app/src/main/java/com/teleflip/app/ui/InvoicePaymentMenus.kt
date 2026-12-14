package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Keypad-only invoice checkout and payment receipt flows, kept in their own
 * holder alongside BotButtonMenus and MiniAppDialogs so TelegramFeatureMenus
 * stays lean. Uses OptionsMenuDialog (which extends BaseDialog to restore focus
 * to the originating message on dismissal) and notify (which announces status
 * and errors to screen readers via StatusMessageDispatcher).
 */
class InvoicePaymentMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val starsTopUpRecovery: StarsTopUpRecoveryCoordinator? = null,
) {
    fun openInvoice(message: MessageModel) {
        if (message.invoiceReceiptMessageId != 0L) {
            showReceipt(message)
            return
        }
        notify("Checking payment details…", false)
        manager.quoteInvoice(message.chatId, message.id) { quote, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                when (quote) {
                    is TelegramManager.InvoiceQuote.Stars -> showStarsConfirmation(message, quote)
                    is TelegramManager.InvoiceQuote.Unsupported -> showUnsupportedSummary(message, quote)
                    null -> notify(error ?: "Unable to load payment details", true)
                }
            }
        }
    }

    fun showReceipt(message: MessageModel) {
        val receiptMessageId =
            when {
                message.mediaType == MediaType.INVOICE && message.invoiceReceiptMessageId != 0L ->
                    message.invoiceReceiptMessageId
                else -> message.id
            }
        notify("Loading payment receipt…", false)
        manager.loadPaymentReceipt(
            chatId = message.chatId,
            messageId = receiptMessageId,
            fallbackTitle = message.invoiceTitle,
            fallbackSeller = message.senderName,
        ) { summary, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (summary == null) {
                    notify(error ?: "Unable to load payment receipt", true)
                    return@runOnUiThread
                }
                val lines = InvoicePaymentPolicy.formatReceiptSummaryLines(summary.details)
                menu(
                    "Payment receipt\n${lines.joinToString("\n")}",
                    listOf(MenuOption(1, "Close") {}),
                )
            }
        }
    }

    private fun showStarsConfirmation(
        message: MessageModel,
        quote: TelegramManager.InvoiceQuote.Stars,
    ) {
        val title = quote.title.ifBlank { message.invoiceTitle.ifBlank { "Bot Invoice" } }
        val isSubscription = quote.subscriptionPeriodSeconds > 0
        val amountText = InvoicePaymentPolicy.formatStarsPrice(quote.stars, quote.subscriptionPeriodSeconds)
        val descLine = quote.description.trim().takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
        val header =
            if (isSubscription) {
                "Subscribe to $title?$descLine\nServer price: $amountText\nRenews automatically until canceled."
            } else {
                "Pay $title?$descLine\nServer price: $amountText"
            }
        menu(
            header,
            listOf(
                MenuOption(1, "Cancel") {},
                MenuOption(2, "Pay $amountText") {
                    submitStarsPayment(message, quote, title, amountText, isRecoveryRetry = false)
                },
            ),
        )
    }

    private fun submitStarsPayment(
        message: MessageModel,
        quote: TelegramManager.InvoiceQuote.Stars,
        title: String,
        amountText: String,
        isRecoveryRetry: Boolean,
    ) {
        val isSubscription = quote.subscriptionPeriodSeconds > 0
        notify(
            if (isSubscription) "Processing Stars subscription…" else "Processing Stars payment…",
            false,
        )
        manager.purchaseInvoiceWithResult(quote) { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                when (result) {
                    is TelegramManager.StarsPurchaseResult.Success -> {
                        starsTopUpRecovery?.clearPendingRecovery()
                        val successMsg =
                            if (isSubscription) {
                                "Subscribed to $title ($amountText). Receipt updated in chat."
                            } else {
                                "Paid $amountText for $title. Receipt updated in chat."
                            }
                        notify(successMsg, false)
                    }
                    is TelegramManager.StarsPurchaseResult.Failure -> {
                        handleInvoiceFailure(message, quote, title, amountText, isRecoveryRetry, result)
                    }
                }
            }
        }
    }

    private fun handleInvoiceFailure(
        message: MessageModel,
        quote: TelegramManager.InvoiceQuote.Stars,
        title: String,
        amountText: String,
        isRecoveryRetry: Boolean,
        failure: TelegramManager.StarsPurchaseResult.Failure,
    ) {
        when (failure.kind) {
            TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS -> {
                if (starsTopUpRecovery != null) {
                    starsTopUpRecovery.promptInsufficientStars(
                        StarsTopUpRecoveryCoordinator.RecoveryTarget.BotInvoice(
                            quote = quote,
                            message = message,
                            title = title,
                            onRetry = { retryQuote ->
                                submitStarsPayment(message, retryQuote, title, amountText, isRecoveryRetry = true)
                            },
                        ),
                    )
                } else {
                    notify(failure.message, true)
                }
            }
            TelegramManager.StarsPaymentErrorKind.QUOTE_EXPIRED -> {
                starsTopUpRecovery?.clearPendingRecovery()
                if (isRecoveryRetry) {
                    openInvoice(message)
                } else {
                    notify(failure.message, true)
                }
            }
            else -> {
                starsTopUpRecovery?.clearPendingRecovery()
                notify(failure.message, true)
            }
        }
    }

    private fun showUnsupportedSummary(
        message: MessageModel,
        quote: TelegramManager.InvoiceQuote.Unsupported,
    ) {
        val details =
            if (quote.details.title.isBlank() && message.invoiceTitle.isNotBlank()) {
                quote.details.copy(title = message.invoiceTitle)
            } else {
                quote.details
            }
        val lines = InvoicePaymentPolicy.formatUnsupportedCheckoutLines(details)
        notify(lines.last(), false)
        menu(
            "Invoice summary\n${lines.joinToString("\n")}",
            listOf(MenuOption(1, "Close") {}),
        )
    }
}
