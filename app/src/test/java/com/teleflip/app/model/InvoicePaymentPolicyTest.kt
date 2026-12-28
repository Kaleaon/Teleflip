package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoicePaymentPolicyTest {
    @Test
    fun formatAmountHandlesStarsAndFiatCurrencies() {
        assertEquals("⭐ 1 Star (XTR)", InvoicePaymentPolicy.formatAmount("XTR", 1L))
        assertEquals("⭐ 50 Stars (XTR)", InvoicePaymentPolicy.formatAmount("xtr", 50L))
        assertEquals("USD 12.50", InvoicePaymentPolicy.formatAmount("USD", 1250L))
        assertEquals("EUR 0.99", InvoicePaymentPolicy.formatAmount("EUR", 99L))
        assertEquals("JPY 500", InvoicePaymentPolicy.formatAmount("JPY", 500L))
        assertEquals("KWD 1.250", InvoicePaymentPolicy.formatAmount("KWD", 1250L))
        assertTrue(InvoicePaymentPolicy.isStarsCurrency("XTR"))
        assertFalse(InvoicePaymentPolicy.isStarsCurrency("USD"))
    }

    @Test
    fun formatInvoiceTextIncludesTitleDescriptionPriceAndFlags() {
        val text =
            InvoicePaymentPolicy.formatInvoiceText(
                InvoicePaymentPolicy.InvoiceDisplay(
                    title = "Pro Sticker Pack",
                    description = "20 animated stickers",
                    currency = "XTR",
                    totalAmount = 75L,
                    isTest = true,
                    isPaid = false,
                ),
            )
        assertTrue(text.contains("Pro Sticker Pack"))
        assertTrue(text.contains("20 animated stickers"))
        assertTrue(text.contains("⭐ 75 Stars (XTR)"))
        assertTrue(text.contains("TEST"))
        assertFalse(text.contains("[Message]"))
    }

    @Test
    fun formatInvoiceBadgeMarksPaidTestAndStars() {
        val unpaidStars = InvoicePaymentPolicy.formatInvoiceBadge("XTR", 50L, isTest = false, isPaid = false)
        assertTrue(unpaidStars.contains("Press OK to Pay"))
        assertTrue(unpaidStars.contains("50 Stars"))

        val unpaidFiatTest = InvoicePaymentPolicy.formatInvoiceBadge("USD", 1999L, isTest = true, isPaid = false)
        assertTrue(unpaidFiatTest.contains("TEST"))
        assertTrue(unpaidFiatTest.contains("USD 19.99"))
        assertTrue(unpaidFiatTest.contains("Press OK for Details"))

        val paid = InvoicePaymentPolicy.formatInvoiceBadge("XTR", 50L, isTest = false, isPaid = true)
        assertTrue(paid.contains("Paid Invoice"))
        assertTrue(paid.contains("Press OK for Receipt"))
    }

    @Test
    fun shippingAddressNeedShowsOnlyOnUnpaidInvoices() {
        val unpaid =
            InvoicePaymentPolicy.formatInvoiceText(
                InvoicePaymentPolicy.InvoiceDisplay(
                    title = "Printed Poster",
                    description = "",
                    currency = "USD",
                    totalAmount = 2500L,
                    needShippingAddress = true,
                ),
            )
        assertTrue(unpaid.contains("Needs shipping address"))
        val paid =
            InvoicePaymentPolicy.formatInvoiceText(
                InvoicePaymentPolicy.InvoiceDisplay(
                    title = "Printed Poster",
                    description = "",
                    currency = "USD",
                    totalAmount = 2500L,
                    isPaid = true,
                    needShippingAddress = true,
                ),
            )
        assertFalse(paid.contains("Needs shipping address"))
        val badge = InvoicePaymentPolicy.formatInvoiceBadge("USD", 2500L, isTest = false, isPaid = false, needShippingAddress = true)
        assertTrue(badge.contains("Needs shipping address"))
        val plainBadge = InvoicePaymentPolicy.formatInvoiceBadge("USD", 2500L, isTest = false, isPaid = false)
        assertFalse(plainBadge.contains("shipping"))
    }

    @Test
    fun formatReceiptTextAndBadgeIncludeItemAmountCurrencyAndRecurringStatus() {
        val normal =
            InvoicePaymentPolicy.formatReceiptText(
                InvoicePaymentPolicy.ReceiptDisplay(
                    invoiceName = "Pro Sticker Pack",
                    currency = "XTR",
                    totalAmount = 75L,
                ),
            )
        assertTrue(normal.contains("Pro Sticker Pack"))
        assertTrue(normal.contains("⭐ 75 Stars (XTR)"))
        assertFalse(normal.contains("Recurring"))

        val recurring =
            InvoicePaymentPolicy.formatReceiptText(
                InvoicePaymentPolicy.ReceiptDisplay(
                    invoiceName = "Monthly Club",
                    currency = "USD",
                    totalAmount = 499L,
                    isRecurring = true,
                    isFirstRecurring = true,
                ),
            )
        assertTrue(recurring.contains("Monthly Club"))
        assertTrue(recurring.contains("USD 4.99"))
        assertTrue(recurring.contains("First recurring payment"))

        val badge = InvoicePaymentPolicy.formatReceiptBadge(isRecurring = true, isFirstRecurring = false)
        assertTrue(badge.contains("Recurring payment"))
    }

    @Test
    fun formatUnsupportedCheckoutLinesShowsItemizedFiatAndOfficialNotice() {
        val lines =
            InvoicePaymentPolicy.formatUnsupportedCheckoutLines(
                InvoicePaymentPolicy.UnsupportedCheckout(
                    title = "Coffee Mug",
                    description = "Ceramic 12oz",
                    currency = "USD",
                    totalAmount = 1750L,
                    priceParts =
                        listOf(
                            InvoicePaymentPolicy.PricePart("Mug", 1500L),
                            InvoicePaymentPolicy.PricePart("Tax", 250L),
                        ),
                    isTest = true,
                ),
            )
        assertTrue(lines.any { it.contains("[TEST] Coffee Mug") })
        assertTrue(lines.any { it.contains("Mug: USD 15.00") })
        assertTrue(lines.any { it.contains("Tax: USD 2.50") })
        assertTrue(lines.any { it.contains("Total: USD 17.50") })
        assertTrue(lines.last().contains("official Telegram"))
    }

    @Test
    fun formatStarsPriceHandlesOneTimeAndRecurringSubscriptions() {
        assertEquals("⭐ 50 Stars (XTR)", InvoicePaymentPolicy.formatStarsPrice(50L))
        assertEquals("⭐ 1 Star (XTR)", InvoicePaymentPolicy.formatStarsPrice(1L, 0))
        assertEquals("⭐ 100 Stars / month (XTR)", InvoicePaymentPolicy.formatStarsPrice(100L, 30 * 86_400))
        assertEquals("⭐ 1 Star / day (XTR)", InvoicePaymentPolicy.formatStarsPrice(1L, 86_400))
        assertEquals("⭐ 25 Stars / 7 days (XTR)", InvoicePaymentPolicy.formatStarsPrice(25L, 7 * 86_400))
    }

    @Test
    fun formatUnsupportedCheckoutLinesHandlesRecurringFiatInvoices() {
        val lines =
            InvoicePaymentPolicy.formatUnsupportedCheckoutLines(
                InvoicePaymentPolicy.UnsupportedCheckout(
                    title = "Pro Plan",
                    description = "Monthly fiat billing",
                    currency = "USD",
                    totalAmount = 999L,
                    subscriptionPeriodSeconds = 30 * 86_400,
                ),
            )
        assertTrue(lines.any { it.contains("Total: USD 9.99") })
        assertTrue(lines.any { it.contains("Recurring / 30 days") })
        assertTrue(lines.last().contains("official Telegram"))
    }

    @Test
    fun paymentFailureMessageHandlesVerificationAndErrors() {
        val verify = InvoicePaymentPolicy.paymentFailureMessage(null, "https://example.com/3ds")
        assertTrue(verify.contains("external verification"))
        assertTrue(InvoicePaymentPolicy.paymentFailureMessage("BALANCE_TOO_LOW", "").contains("Insufficient Telegram Stars"))
        assertTrue(InvoicePaymentPolicy.paymentFailureMessage("INSUFFICIENT_STARS", "").contains("Insufficient Telegram Stars"))
        assertEquals("NETWORK_ERROR", InvoicePaymentPolicy.paymentFailureMessage("NETWORK_ERROR", ""))
        assertTrue(InvoicePaymentPolicy.paymentFailureMessage(null, null).contains("not completed"))
    }
}
