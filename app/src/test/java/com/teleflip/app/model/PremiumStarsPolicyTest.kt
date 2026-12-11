package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PremiumStarsPolicyTest {
    @Test
    fun `star amounts group thousands and trim nanostar fractions`() {
        assertEquals("0", PremiumStarsPolicy.starAmountLabel(0, 0))
        assertEquals("1,234", PremiumStarsPolicy.starAmountLabel(1234, 0))
        assertEquals(
            "1,234.5",
            PremiumStarsPolicy.starAmountLabel(1234, 500_000_000),
        )
        assertEquals(
            "0.000000001",
            PremiumStarsPolicy.starAmountLabel(0, 1),
        )
        assertEquals("-50", PremiumStarsPolicy.starAmountLabel(-50, 0))
        assertEquals(
            "-1.25",
            PremiumStarsPolicy.starAmountLabel(-1, -250_000_000),
        )
    }

    @Test
    fun `signed labels mark incoming stars with a plus`() {
        assertEquals("+100", PremiumStarsPolicy.signedStarLabel(100, 0))
        assertEquals("-100", PremiumStarsPolicy.signedStarLabel(-100, 0))
        assertEquals("+0", PremiumStarsPolicy.signedStarLabel(0, 0))
    }

    @Test
    fun `prices read as stars for XTR and decimals for fiat`() {
        assertEquals(
            "💎 1 month: ⭐ 1,000 Stars",
            PremiumStarsPolicy.paymentOptionLine(
                PremiumStarsPolicy.PaymentOption(
                    monthCount = 1,
                    amount = 1000,
                    currency = "XTR",
                ),
            ),
        )
        assertEquals(
            "💎 1 month: USD 4.99",
            PremiumStarsPolicy.paymentOptionLine(
                PremiumStarsPolicy.PaymentOption(
                    monthCount = 1,
                    amount = 499,
                    currency = "USD",
                ),
            ),
        )
    }

    @Test
    fun `payment option rows name months discount and current plan`() {
        assertEquals(
            "💎 1 month: USD 4.99",
            PremiumStarsPolicy.paymentOptionLine(
                PremiumStarsPolicy.PaymentOption(
                    monthCount = 1,
                    amount = 499,
                    currency = "USD",
                ),
            ),
        )
        assertEquals(
            "💎 12 months: USD 35.99 (-37%) (current plan)",
            PremiumStarsPolicy.paymentOptionLine(
                PremiumStarsPolicy.PaymentOption(
                    monthCount = 12,
                    amount = 3599,
                    currency = "USD",
                    discountPercentage = 37,
                    isCurrent = true,
                ),
            ),
        )
        assertTrue(
            PremiumStarsPolicy.paymentOptionLine(
                PremiumStarsPolicy.PaymentOption(
                    monthCount = 6,
                    amount = 1500,
                    currency = "XTR",
                    isUpgrade = true,
                ),
            ).endsWith("(upgrade)"),
        )
    }

    @Test
    fun `transaction kinds read in plain words`() {
        assertEquals(
            "Premium purchase",
            PremiumStarsPolicy.transactionKindLabel("PremiumPurchase"),
        )
        assertEquals(
            "Gift sent",
            PremiumStarsPolicy.transactionKindLabel("GiftPurchase"),
        )
        assertEquals(
            "Paid group call message send",
            PremiumStarsPolicy.transactionKindLabel(
                "PaidGroupCallMessageSend",
            ),
        )
        assertEquals(
            "Transaction",
            PremiumStarsPolicy.transactionKindLabel(""),
        )
    }

    @Test
    fun `transaction rows carry amount kind refund and date`() {
        assertEquals(
            "⭐ +100 — Giveaway prize",
            PremiumStarsPolicy.transactionLine(
                PremiumStarsPolicy.Transaction(
                    starCount = 100,
                    kind = "GiveawayDeposit",
                ),
            ),
        )
        val line =
            PremiumStarsPolicy.transactionLine(
                PremiumStarsPolicy.Transaction(
                    starCount = -50,
                    isRefund = true,
                    date = 1_700_000_000,
                    kind = "GiftPurchase",
                ),
            )
        assertTrue(line.startsWith("⭐ -50 — Gift sent (refund) (20"))
    }

    @Test
    fun `premium section leads with status then state and options`() {
        val lines =
            PremiumStarsPolicy.premiumLines(
                isPremium = true,
                stateText = "Renews on 2027-01-01",
                options =
                    listOf(
                        PremiumStarsPolicy.PaymentOption(
                            monthCount = 12,
                            amount = 3599,
                            currency = "USD",
                            isCurrent = true,
                        ),
                    ),
            )
        assertEquals("💎 Telegram Premium: active", lines[0])
        assertEquals("Renews on 2027-01-01", lines[1])
        assertEquals(3, lines.size)
        assertEquals(
            "💎 Telegram Premium: not active",
            PremiumStarsPolicy.premiumLines(false, "  ", emptyList())[0],
        )
    }

    @Test
    fun `stars section leads with balance and notes earlier rows`() {
        val empty = PremiumStarsPolicy.starsLines(0, 0, emptyList(), false)
        assertEquals("⭐ Stars balance: 0", empty[0])
        assertEquals("No Stars transactions yet", empty[1])
        val lines =
            PremiumStarsPolicy.starsLines(
                balanceStarCount = 1234,
                balanceNanostarCount = 500_000_000,
                transactions =
                    listOf(
                        PremiumStarsPolicy.Transaction(
                            starCount = 100,
                            kind = "UserDeposit",
                        ),
                    ),
                hasMore = true,
            )
        assertEquals("⭐ Stars balance: 1,234.5", lines[0])
        assertEquals("…and earlier ones", lines.last())
    }

    @Test
    fun `gifts section counts the total and names senders`() {
        assertEquals(
            "🎁 Gifts received: none yet",
            PremiumStarsPolicy.giftsLines(0, emptyList())[0],
        )
        val lines =
            PremiumStarsPolicy.giftsLines(
                totalCount = 3,
                gifts =
                    listOf(
                        PremiumStarsPolicy.Gift(
                            senderName = "Ann",
                            starCount = 25,
                            isSaved = true,
                        ),
                        PremiumStarsPolicy.Gift(
                            isUpgraded = true,
                            uniqueNumber = 42,
                            isPinned = true,
                        ),
                    ),
            )
        assertEquals("🎁 Gifts received: 3", lines[0])
        assertEquals("🎁 From Ann — 25 Stars, saved", lines[1])
        assertEquals(
            "🎁 From someone — upgraded gift #42, pinned",
            lines[2],
        )
        assertEquals("…and 1 more", lines[3])
    }
}
