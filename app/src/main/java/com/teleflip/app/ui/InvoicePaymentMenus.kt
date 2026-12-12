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
        val amountText = InvoicePaymentPolicy.formatAmount(InvoicePaymentPolicy.STARS_CURRENCY, quote.stars)
        val descLine = quote.description.trim().takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
        val header = "Pay $title?$descLine\nServer price: $amountText"
        menu(
            header,
            listOf(
                MenuOption(1, "Cancel") {},
                MenuOption(2, "Pay $amountText") {
                    submitStarsPayment(quote, title, amountText)
                },
            ),
        )
    }

    private fun submitStarsPayment(
        quote: TelegramManager.InvoiceQuote.Stars,
        title: String,
        amountText: String,
    ) {
        notify("Processing Stars payment…", false)
        manager.purchaseInvoice(quote) { paid, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (paid) {
                    notify("Paid $amountText for $title. Receipt updated in chat.", false)
                } else {
                    notify(error ?: "Payment failed", true)
                }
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
