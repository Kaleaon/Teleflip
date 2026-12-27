package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.browser.MiniAppBridge
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UiText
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

    /**
     * Opens a Mini App invoice by slug (`TdApi.InputInvoiceName`) and invokes
     * [onStatus] once with `paid`, `cancelled`, or `failed`.
     */
    fun openInvoiceBySlug(
        slug: String,
        onStatus: (String) -> Unit,
    ) {
        var reported = false
        val reportOnce: (String) -> Unit = { status ->
            if (!reported) {
                reported = true
                onStatus(status)
            }
        }
        notify("Checking payment details…", false)
        manager.quoteInvoiceByName(slug) { quote, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) {
                    reportOnce(MiniAppBridge.INVOICE_STATUS_CANCELLED)
                    return@runOnUiThread
                }
                when (quote) {
                    is TelegramManager.InvoiceQuote.Stars -> showSlugStarsConfirmation(quote, reportOnce)
                    is TelegramManager.InvoiceQuote.Unsupported -> showSlugUnsupportedSummary(quote, reportOnce)
                    null -> {
                        notify(error ?: "Unable to load payment details", true)
                        reportOnce(MiniAppBridge.INVOICE_STATUS_FAILED)
                    }
                }
            }
        }
    }

    private fun showSlugStarsConfirmation(
        quote: TelegramManager.InvoiceQuote.Stars,
        reportOnce: (String) -> Unit,
    ) {
        val title = quote.title.ifBlank { "Bot Invoice" }
        val isSubscription = quote.subscriptionPeriodSeconds > 0
        val amountText = InvoicePaymentPolicy.formatStarsPrice(quote.stars, quote.subscriptionPeriodSeconds)
        val descLine = quote.description.trim().takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
        val header =
            if (isSubscription) {
                "Subscribe to $title?$descLine\nServer price: $amountText\nRenews automatically until canceled."
            } else {
                "Pay $title?$descLine\nServer price: $amountText"
            }
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_invoice_payment_menus_cancel)) { reportOnce(MiniAppBridge.INVOICE_STATUS_CANCELLED) },
                MenuOption(2, UiText.resource(R.string.menu_invoice_payment_menus_pay, amountText)) {
                    submitSlugStarsPayment(quote, title, amountText, reportOnce)
                },
            )
        OptionsMenuDialog(
            activity,
            header,
            options,
            onCancel = { reportOnce(MiniAppBridge.INVOICE_STATUS_CANCELLED) },
        ).show()
    }

    private fun submitSlugStarsPayment(
        quote: TelegramManager.InvoiceQuote.Stars,
        title: String,
        amountText: String,
        reportOnce: (String) -> Unit,
    ) {
        val isSubscription = quote.subscriptionPeriodSeconds > 0
        notify(
            if (isSubscription) "Processing Stars subscription…" else "Processing Stars payment…",
            false,
        )
        manager.purchaseInvoiceWithResult(quote) { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) {
                    reportOnce(
                        if (result is TelegramManager.StarsPurchaseResult.Success) {
                            MiniAppBridge.INVOICE_STATUS_PAID
                        } else {
                            MiniAppBridge.INVOICE_STATUS_FAILED
                        },
                    )
                    return@runOnUiThread
                }
                when (result) {
                    is TelegramManager.StarsPurchaseResult.Success -> {
                        notify(
                            if (isSubscription) "Subscribed to $title ($amountText)." else "Paid $amountText for $title.",
                            false,
                        )
                        reportOnce(MiniAppBridge.INVOICE_STATUS_PAID)
                    }
                    is TelegramManager.StarsPurchaseResult.Failure -> {
                        notify(result.message, true)
                        reportOnce(MiniAppBridge.INVOICE_STATUS_FAILED)
                    }
                }
            }
        }
    }

    private fun showSlugUnsupportedSummary(
        quote: TelegramManager.InvoiceQuote.Unsupported,
        reportOnce: (String) -> Unit,
    ) {
        val lines = InvoicePaymentPolicy.formatUnsupportedCheckoutLines(quote.details)
        notify(lines.last(), false)
        OptionsMenuDialog(
            activity,
            "Invoice summary\n${lines.joinToString("\n")}",
            listOf(MenuOption(1, UiText.resource(R.string.menu_invoice_payment_menus_close)) { reportOnce(MiniAppBridge.INVOICE_STATUS_FAILED) }),
            onCancel = { reportOnce(MiniAppBridge.INVOICE_STATUS_FAILED) },
        ).show()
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
                    listOf(MenuOption(1, UiText.resource(R.string.menu_invoice_payment_menus_close)) {}),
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
                MenuOption(1, UiText.resource(R.string.menu_invoice_payment_menus_cancel)) {},
                MenuOption(2, UiText.resource(R.string.menu_invoice_payment_menus_pay, amountText)) {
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
            listOf(MenuOption(1, UiText.resource(R.string.menu_invoice_payment_menus_close)) {}),
        )
    }
}
