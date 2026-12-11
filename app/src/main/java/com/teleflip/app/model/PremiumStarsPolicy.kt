package com.teleflip.app.model

/**
 * Premium, Stars and gifts display (parity queue C11).
 *
 * Display only: whether the account has Premium and what the
 * current plan options cost, the Stars balance with recent
 * transactions, and the received-gifts count with recent gifts.
 * Buying anything is a later step and must never go through
 * Google Play billing (no Play Store on the Schok); the prices
 * shown here are read from TDLib, never acted on.
 */
object PremiumStarsPolicy {
    /** One Premium plan option as TDLib prices it. */
    data class PaymentOption(
        val monthCount: Int = 0,
        val amount: Long = 0,
        val currency: String = "",
        val discountPercentage: Int = 0,
        val isCurrent: Boolean = false,
        val isUpgrade: Boolean = false,
    )

    /** One Stars transaction, kind keyed by TDLib type name. */
    data class Transaction(
        val starCount: Long = 0,
        val nanostarCount: Int = 0,
        val isRefund: Boolean = false,
        val date: Int = 0,
        val kind: String = "",
    )

    /** One received gift, sender name already resolved. */
    data class Gift(
        val senderName: String = "",
        val starCount: Long = 0,
        val isUpgraded: Boolean = false,
        val uniqueNumber: Int = 0,
        val isSaved: Boolean = false,
        val isPinned: Boolean = false,
        val date: Int = 0,
    )

    /**
     * Star amount label: "1,234", "1,234.5" when nanostars
     * (billionths) carry a fraction, "-50" for spending.
     */
    fun starAmountLabel(
        starCount: Long,
        nanostarCount: Int,
    ): String {
        val sign = if (starCount < 0 || nanostarCount < 0) "-" else ""
        val whole =
            java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)
                .format(kotlin.math.abs(starCount))
        val nano = kotlin.math.abs(nanostarCount)
        if (nano == 0) return "$sign$whole"
        val fraction =
            String.format(java.util.Locale.US, "%09d", nano)
                .trimEnd('0')
        return "$sign$whole.$fraction"
    }

    /** Signed transaction amount: "+100" in, "-50" out. */
    fun signedStarLabel(
        starCount: Long,
        nanostarCount: Int,
    ): String {
        val label = starAmountLabel(starCount, nanostarCount)
        return if (label.startsWith("-")) label else "+$label"
    }

    /** "12 months: USD 35.99 (-37%) (current plan)" style row. */
    fun paymentOptionLine(option: PaymentOption): String {
        val months =
            when (option.monthCount) {
                1 -> "1 month"
                else -> "${option.monthCount} months"
            }
        // "XTR" is Telegram Stars (whole stars); anything else is
        // a fiat currency in its smallest unit, two decimals.
        val price =
            when {
                option.currency.equals("XTR", ignoreCase = true) ->
                    "⭐ ${starAmountLabel(option.amount, 0)} Stars"
                option.currency.isBlank() ->
                    starAmountLabel(option.amount, 0)
                else ->
                    "${option.currency} " +
                        String.format(
                            java.util.Locale.US,
                            "%.2f",
                            option.amount / 100.0,
                        )
            }
        val discount =
            if (option.discountPercentage > 0) {
                " (-${option.discountPercentage}%)"
            } else {
                ""
            }
        val marker =
            when {
                option.isCurrent -> " (current plan)"
                option.isUpgrade -> " (upgrade)"
                else -> ""
            }
        return "💎 $months: $price$discount$marker"
    }

    /** Plain-words labels for TDLib star transaction types. */
    private val kindLabels =
        mapOf(
            "PremiumPurchase" to "Premium purchase",
            "GiftPurchase" to "Gift sent",
            "GiftSale" to "Gift sold",
            "GiftUpgrade" to "Gift upgraded",
            "GiftTransfer" to "Gift transferred",
            "UpgradedGiftPurchase" to "Upgraded gift bought",
            "UpgradedGiftSale" to "Upgraded gift sold",
            "BotInvoicePurchase" to "Bot purchase",
            "BotInvoiceSale" to "Bot sale",
            "BotPaidMediaPurchase" to "Paid media bought",
            "BotPaidMediaSale" to "Paid media sold",
            "BotSubscriptionPurchase" to "Bot subscription",
            "BotSubscriptionSale" to "Bot subscription sale",
            "ChannelPaidMediaPurchase" to "Channel paid media bought",
            "ChannelPaidMediaSale" to "Channel paid media sold",
            "ChannelPaidReactionSend" to "Paid reaction sent",
            "ChannelPaidReactionReceive" to "Paid reaction received",
            "ChannelSubscriptionPurchase" to "Channel subscription",
            "ChannelSubscriptionSale" to "Channel subscription sale",
            "PaidMessageSend" to "Paid message sent",
            "PaidMessageReceive" to "Paid message received",
            "GiveawayDeposit" to "Giveaway prize",
            "FragmentDeposit" to "Deposit via Fragment",
            "FragmentWithdrawal" to "Withdrawal via Fragment",
            "UserDeposit" to "Stars bought",
            "PremiumBotDeposit" to "Stars bought",
            "AppStoreDeposit" to "Stars bought",
            "GooglePlayDeposit" to "Stars bought",
            "TelegramAdsWithdrawal" to "Telegram Ads payout",
            "AffiliateProgramCommission" to "Affiliate commission",
            "Unsupported" to "Transaction",
        )

    /**
     * Plain-words label for a TDLib star transaction type;
     * unlisted kinds humanize ("PaidGroupCallMessageSend"
     * becomes "Paid group call message send").
     */
    fun transactionKindLabel(kind: String): String {
        kindLabels[kind]?.let { return it }
        val words =
            kind.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ")
                .trim()
                .lowercase()
        if (words.isEmpty()) return "Transaction"
        return words.replaceFirstChar { it.uppercase() }
    }

    /** "⭐ +100 — Giveaway prize (2026-12-01)" style row. */
    fun transactionLine(transaction: Transaction): String {
        val refund = if (transaction.isRefund) " (refund)" else ""
        return "⭐ ${signedStarLabel(transaction.starCount, transaction.nanostarCount)}" +
            " — ${transactionKindLabel(transaction.kind)}$refund" +
            dateSuffix(transaction.date)
    }

    /** "🎁 From Ann — 25 Stars, saved (2026-12-01)" style row. */
    fun giftLine(gift: Gift): String {
        val sender = gift.senderName.ifBlank { "someone" }
        val kind =
            when {
                gift.isUpgraded && gift.uniqueNumber > 0 ->
                    "upgraded gift #${gift.uniqueNumber}"
                gift.isUpgraded -> "upgraded gift"
                gift.starCount > 0 ->
                    "${starAmountLabel(gift.starCount, 0)} Stars"
                else -> "gift"
            }
        val marks =
            listOfNotNull(
                "pinned".takeIf { gift.isPinned },
                "saved".takeIf { gift.isSaved },
            )
        val markText =
            if (marks.isEmpty()) "" else ", ${marks.joinToString(", ")}"
        return "🎁 From $sender — $kind$markText${dateSuffix(gift.date)}"
    }

    /**
     * Premium section rows. [stateText] is TDLib's own wording
     * (renewal date and the like) and is shown verbatim when it
     * says anything; a blank state falls back to the flag.
     */
    fun premiumLines(
        isPremium: Boolean,
        stateText: String,
        options: List<PaymentOption>,
    ): List<String> {
        val lines = mutableListOf<String>()
        lines.add(
            if (isPremium) {
                "💎 Telegram Premium: active"
            } else {
                "💎 Telegram Premium: not active"
            },
        )
        stateText.trim().takeIf { it.isNotEmpty() }?.let { lines.add(it) }
        options.forEach { lines.add(paymentOptionLine(it)) }
        return lines
    }

    /** Stars section rows: balance first, then recent activity. */
    fun starsLines(
        balanceStarCount: Long,
        balanceNanostarCount: Int,
        transactions: List<Transaction>,
        hasMore: Boolean,
    ): List<String> {
        val lines = mutableListOf<String>()
        lines.add(
            "⭐ Stars balance: " +
                starAmountLabel(balanceStarCount, balanceNanostarCount),
        )
        if (transactions.isEmpty()) {
            lines.add("No Stars transactions yet")
        } else {
            lines.add("Recent transactions:")
            transactions.forEach { lines.add(transactionLine(it)) }
            if (hasMore) lines.add("…and earlier ones")
        }
        return lines
    }

    /** Gifts section rows: total first, then recent gifts. */
    fun giftsLines(
        totalCount: Int,
        gifts: List<Gift>,
    ): List<String> {
        val lines = mutableListOf<String>()
        lines.add(
            when (totalCount) {
                0 -> "🎁 Gifts received: none yet"
                1 -> "🎁 Gifts received: 1"
                else -> "🎁 Gifts received: $totalCount"
            },
        )
        gifts.forEach { lines.add(giftLine(it)) }
        if (totalCount > gifts.size) {
            lines.add("…and ${totalCount - gifts.size} more")
        }
        return lines
    }

    private fun dateSuffix(date: Int): String {
        if (date <= 0) return ""
        val format =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        return " (${format.format(java.util.Date(date * 1000L))})"
    }
}
