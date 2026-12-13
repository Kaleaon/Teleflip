package com.teleflip.app.model

import java.text.DateFormat
import java.util.Currency
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Pure formatting and policy helpers for Telegram bot invoices (Stars and fiat)
 * and payment receipts. Kept free of Android/TDLib runtime dependencies so it is
 * directly unit-testable on the JVM.
 */
object InvoicePaymentPolicy {
    const val STARS_CURRENCY = "XTR"
    const val QUOTE_TTL_MS = 300_000L

    data class PricePart(
        val label: String,
        val amount: Long,
    )

    data class InvoiceDisplay(
        val title: String,
        val description: String,
        val currency: String,
        val totalAmount: Long,
        val isTest: Boolean = false,
        val isPaid: Boolean = false,
    )

    data class ReceiptDisplay(
        val invoiceName: String,
        val currency: String,
        val totalAmount: Long,
        val isRecurring: Boolean = false,
        val isFirstRecurring: Boolean = false,
    )

    data class UnsupportedCheckout(
        val title: String,
        val description: String,
        val currency: String,
        val totalAmount: Long,
        val priceParts: List<PricePart> = emptyList(),
        val isTest: Boolean = false,
        val subscriptionPeriodSeconds: Int = 0,
        val isStarSubscription: Boolean = false,
    )

    data class ReceiptDetails(
        val title: String,
        val sellerName: String,
        val dateSeconds: Int,
        val amountText: String,
        val transactionId: String = "",
        val credentialsTitle: String = "",
    )

    fun isStarsCurrency(currency: String?): Boolean = currency.orEmpty().trim().equals(STARS_CURRENCY, ignoreCase = true)

    fun formatAmount(
        currency: String?,
        totalAmount: Long,
    ): String {
        val code = currency.orEmpty().trim().uppercase(Locale.US)
        if (code == STARS_CURRENCY) {
            val unit = if (abs(totalAmount) == 1L) "Star" else "Stars"
            return "⭐ $totalAmount $unit ($STARS_CURRENCY)"
        }
        val decimals =
            if (code.isBlank()) {
                2
            } else {
                runCatching { Currency.getInstance(code).defaultFractionDigits.coerceAtLeast(0) }.getOrDefault(2)
            }
        val formattedNumber =
            if (decimals <= 0) {
                totalAmount.toString()
            } else {
                var divisor = 1L
                repeat(decimals) { divisor *= 10L }
                val sign = if (totalAmount < 0L) "-" else ""
                val absAmount = abs(totalAmount)
                val major = absAmount / divisor
                val minor = (absAmount % divisor).toString().padStart(decimals, '0')
                "$sign$major.$minor"
            }
        return if (code.isNotEmpty()) "$code $formattedNumber" else formattedNumber
    }

    fun formatInvoiceText(invoice: InvoiceDisplay): String {
        val title = invoice.title.trim().ifBlank { "Bot Invoice" }
        val amount = formatAmount(invoice.currency, invoice.totalAmount)
        val tags =
            buildList {
                if (invoice.isTest) add("TEST")
                if (invoice.isPaid) add("Paid")
            }
        val prefix = if (tags.isEmpty()) "🧾 $title" else "🧾 [${tags.joinToString(" • ")}] $title"
        val description = invoice.description.trim()
        return buildString {
            append(prefix)
            if (description.isNotEmpty()) {
                append("\n")
                append(description)
            }
            append("\n")
            append(amount)
        }
    }

    fun formatInvoiceBadge(
        currency: String,
        totalAmount: Long,
        isTest: Boolean,
        isPaid: Boolean,
    ): String {
        val amount = formatAmount(currency, totalAmount)
        val testTag = if (isTest) "TEST • " else ""
        return when {
            isPaid -> "✅ [${testTag}Paid Invoice • $amount • Press OK for Receipt]"
            isStarsCurrency(currency) -> "🧾 [${testTag}Invoice • $amount • Press OK to Pay]"
            else -> "🧾 [${testTag}Invoice • $amount • Press OK for Details]"
        }
    }

    fun formatReceiptText(receipt: ReceiptDisplay): String {
        val name = receipt.invoiceName.trim().ifBlank { "Bot purchase" }
        val amount = formatAmount(receipt.currency, receipt.totalAmount)
        val recurringTag = recurringLabel(receipt.isRecurring, receipt.isFirstRecurring)
        return buildString {
            append("✅ Payment receipt: ")
            append(name)
            append(" • ")
            append(amount)
            if (recurringTag.isNotEmpty()) {
                append(" • ")
                append(recurringTag)
            }
        }
    }

    fun formatReceiptBadge(
        isRecurring: Boolean,
        isFirstRecurring: Boolean,
    ): String {
        val recurringTag = recurringLabel(isRecurring, isFirstRecurring)
        return if (recurringTag.isNotEmpty()) {
            "🧾 [Payment Receipt • $recurringTag • Press OK for Summary]"
        } else {
            "🧾 [Payment Receipt • Press OK for Summary]"
        }
    }

    fun formatUnsupportedCheckoutLines(checkout: UnsupportedCheckout): List<String> {
        val lines = mutableListOf<String>()
        val title = checkout.title.trim().ifBlank { "Bot Invoice" }
        val header = if (checkout.isTest) "[TEST] $title" else title
        lines.add(header)
        val desc = checkout.description.trim()
        if (desc.isNotEmpty()) {
            lines.add(desc)
        }
        if (checkout.isStarSubscription) {
            val amount = formatAmount(STARS_CURRENCY, checkout.totalAmount)
            val period =
                if (checkout.subscriptionPeriodSeconds <= 0) {
                    ""
                } else {
                    val days = checkout.subscriptionPeriodSeconds / 86_400
                    if (days > 0) " / $days days" else " / ${checkout.subscriptionPeriodSeconds} sec"
                }
            lines.add("Subscription: $amount$period")
            lines.add("Recurring Stars subscriptions require official Telegram on another device.")
        } else {
            checkout.priceParts.forEach { part ->
                val partLabel = part.label.trim().ifBlank { "Item" }
                lines.add("$partLabel: ${formatAmount(checkout.currency, part.amount)}")
            }
            val total =
                if (checkout.totalAmount > 0L) {
                    checkout.totalAmount
                } else {
                    checkout.priceParts.sumOf { it.amount }
                }
            lines.add("Total: ${formatAmount(checkout.currency, total)}")
            if (checkout.subscriptionPeriodSeconds > 0) {
                val days = checkout.subscriptionPeriodSeconds / 86_400
                val period = if (days > 0) " / $days days" else " / ${checkout.subscriptionPeriodSeconds} sec"
                lines.add("Recurring$period")
            }
            lines.add("Card and recurring checkout requires official Telegram on another device.")
        }
        return lines
    }

    fun formatReceiptSummaryLines(details: ReceiptDetails): List<String> {
        val lines = mutableListOf<String>()
        lines.add("Item: ${details.title.trim().ifBlank { "Bot purchase" }}")
        lines.add("Seller: ${details.sellerName.trim().ifBlank { "Telegram Bot" }}")
        if (details.dateSeconds > 0) {
            val formattedDate =
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.US)
                    .format(Date(details.dateSeconds.toLong() * 1000L))
            lines.add("Date: $formattedDate")
        }
        lines.add("Paid: ${details.amountText.trim()}")
        if (details.credentialsTitle.isNotBlank()) {
            lines.add("Method: ${details.credentialsTitle.trim()}")
        }
        if (details.transactionId.isNotBlank()) {
            lines.add("Transaction: ${details.transactionId.trim()}")
        }
        return lines
    }

    fun paymentFailureMessage(
        error: String?,
        verificationUrl: String?,
    ): String {
        val cleanError = error.orEmpty().trim()
        return when {
            !verificationUrl.isNullOrBlank() ->
                "Payment requires external verification in official Telegram and was not completed."
            StarsPaymentErrorMatcher.isInsufficientStarsError(cleanError) ->
                StarsPaymentErrorMatcher.INSUFFICIENT_STARS_MESSAGE
            cleanError.isNotEmpty() -> cleanError
            else -> "Payment was not completed. Check your Stars balance and try again."
        }
    }

    private fun recurringLabel(
        isRecurring: Boolean,
        isFirstRecurring: Boolean,
    ): String =
        when {
            isFirstRecurring -> "First recurring payment"
            isRecurring -> "Recurring payment"
            else -> ""
        }
}
