package com.teleflip.app.model

/**
 * Giveaways and boosts display (parity queue C13).
 *
 * Display only: giveaway, winners, gift-code, gifted-Premium/
 * Stars and chat-boost messages render as plain-words rows
 * instead of "[Message]", and a chat's boost status (level,
 * boosts, prepaid giveaways) reads as D-pad menu lines.
 * Launching a prepaid giveaway is queue D3
 * (GiveawayLaunchPolicy); boosting a chat and redeeming a
 * gift code are later steps. The gift code itself
 * is never put in the row text — message text is cached and
 * can surface in notifications, and the code is redeemable.
 */
object GiveawayBoostPolicy {
    /** One giveaway announcement, prize already flattened. */
    data class Giveaway(
        val winnerCount: Int = 0,
        val monthCount: Int = 0,
        val starCount: Long = 0,
        val winnersSelectionDate: Int = 0,
        val prizeDescription: String = "",
        val onlyNewMembers: Boolean = false,
        val hasPublicWinners: Boolean = false,
        val additionalChatCount: Int = 0,
        val countryCodes: String = "",
    )

    /** One giveaway-winners announcement. */
    data class Winners(
        val winnerCount: Int = 0,
        val monthCount: Int = 0,
        val starCount: Long = 0,
        val unclaimedPrizeCount: Int = 0,
        val wasRefunded: Boolean = false,
        val prizeDescription: String = "",
        val onlyNewMembers: Boolean = false,
        val actualWinnersSelectionDate: Int = 0,
        val additionalChatCount: Int = 0,
    )

    /** One prepaid giveaway waiting on a chat. */
    data class Prepaid(
        val id: Long = 0,
        val winnerCount: Int = 0,
        val monthCount: Int = 0,
        val starCount: Long = 0,
        val boostCount: Int = 0,
    )

    /** A chat's boost status, as TDLib reports it. */
    data class BoostStatus(
        val level: Int = 0,
        val boostCount: Int = 0,
        val currentLevelBoostCount: Int = 0,
        val nextLevelBoostCount: Int = 0,
        val giftCodeBoostCount: Int = 0,
        val appliedSlotCount: Int = 0,
        val premiumMemberCount: Int = 0,
        val premiumMemberPercentage: Double = 0.0,
        val boostUrl: String = "",
        val prepaidGiveaways: List<Prepaid> = emptyList(),
    )

    /** "3 months of Premium", "500 Stars", or "a prize". */
    fun prizeLabel(
        monthCount: Int,
        starCount: Long,
    ): String =
        when {
            monthCount == 1 -> "1 month of Premium"
            monthCount > 1 -> "$monthCount months of Premium"
            starCount == 1L -> "1 Star"
            starCount > 1 -> "$starCount Stars"
            else -> "a prize"
        }

    /** Giveaway announcement row for the message list. */
    fun giveawayLabel(giveaway: Giveaway): String {
        val winners =
            if (giveaway.winnerCount == 1) {
                "1 winner"
            } else {
                "${giveaway.winnerCount} winners"
            }
        val base =
            "🎁 [Giveaway: $winners × " +
                prizeLabel(giveaway.monthCount, giveaway.starCount)
        val picked = pickedLabel(giveaway.winnersSelectionDate)
        val extra =
            listOf(
                giveaway.prizeDescription.trim(),
                if (giveaway.onlyNewMembers) "new members only" else "",
                if (giveaway.hasPublicWinners) "public winners" else "",
                otherChatsLabel(giveaway.additionalChatCount),
                countriesLabel(giveaway.countryCodes),
            ).filter { it.isNotBlank() }
        val suffix = if (extra.isEmpty()) "" else " (${extra.joinToString(", ")})"
        return "$base$picked$suffix]"
    }

    /** Winners announcement row for the message list. */
    fun winnersLabel(winners: Winners): String {
        if (winners.wasRefunded) return "🎁 [Giveaway refunded]"
        val count =
            if (winners.winnerCount == 1) {
                "1 winner"
            } else {
                "${winners.winnerCount} winners"
            }
        val unclaimed =
            if (winners.unclaimedPrizeCount > 0) {
                ", ${winners.unclaimedPrizeCount} unclaimed"
            } else {
                ""
            }
        val picked = pickedLabel(winners.actualWinnersSelectionDate)
        val extra =
            listOf(
                winners.prizeDescription.trim(),
                if (winners.onlyNewMembers) "new members only" else "",
                otherChatsLabel(winners.additionalChatCount),
            ).filter { it.isNotBlank() }
        val suffix = if (extra.isEmpty()) "" else " (${extra.joinToString(", ")})"
        return "🏆 [Giveaway winners: $count × " +
            prizeLabel(winners.monthCount, winners.starCount) +
            "$unclaimed$picked$suffix]"
    }

    /** Giveaway-completed service row. */
    fun completedLabel(
        winnerCount: Int,
        isStarGiveaway: Boolean,
        unclaimedPrizeCount: Int,
    ): String {
        val kind = if (isStarGiveaway) "Stars giveaway" else "Giveaway"
        val winners =
            if (winnerCount == 1) "1 winner" else "$winnerCount winners"
        val unclaimed =
            if (unclaimedPrizeCount > 0) {
                ", $unclaimedPrizeCount unclaimed"
            } else {
                ""
            }
        return "🎁 [$kind finished: $winners$unclaimed]"
    }

    /** Stars won in a giveaway, or gifted, as a row. */
    fun starsLabel(
        starCount: Long,
        wonInGiveaway: Boolean,
        isUnclaimed: Boolean = false,
    ): String {
        val stars = prizeLabel(0, starCount)
        val unclaimed = if (isUnclaimed) " — unclaimed" else ""
        return if (wonInGiveaway) {
            "⭐ [Won $stars in a giveaway$unclaimed]"
        } else {
            "⭐ [Gifted $stars$unclaimed]"
        }
    }

    /**
     * Premium gift-code row. The code text itself stays out of
     * the row (see class note); [isUnclaimed] says whether it
     * can still be redeemed.
     */
    fun giftCodeLabel(
        monthCount: Int,
        dayCount: Int,
        isFromGiveaway: Boolean,
        isUnclaimed: Boolean,
    ): String {
        val source = if (isFromGiveaway) " from a giveaway" else ""
        val state = if (isUnclaimed) " — unclaimed" else ""
        return "🎁 [Premium gift code$source: " +
            "${premiumDurationLabel(monthCount, dayCount)}$state]"
    }

    /** Gifted-Premium row. */
    fun giftedPremiumLabel(
        monthCount: Int,
        dayCount: Int,
    ): String = "💎 [Gifted Premium: ${premiumDurationLabel(monthCount, dayCount)}]"

    /** Chat-boost service row. */
    fun boostLabel(boostCount: Int): String =
        if (boostCount == 1) {
            "🚀 [Boosted this chat]"
        } else {
            "🚀 [Boosted this chat ×$boostCount]"
        }

    /** Boost status as D-pad menu lines. */
    fun boostStatusLines(status: BoostStatus): List<String> {
        val lines = mutableListOf<String>()
        lines += "🚀 Boost level ${status.level}"
        val toNext = status.nextLevelBoostCount - status.boostCount
        lines +=
            when {
                status.nextLevelBoostCount <= 0 ->
                    "Boosts: ${status.boostCount} (top level)"
                toNext > 0 ->
                    "Boosts: ${status.boostCount} of " +
                        "${status.nextLevelBoostCount} for level " +
                        "${status.level + 1} ($toNext to go)"
                else -> "Boosts: ${status.boostCount}"
            }
        if (status.appliedSlotCount > 0) {
            lines += "Your boosts here: ${status.appliedSlotCount}"
        }
        if (status.giftCodeBoostCount > 0) {
            lines += "Boosts from gift codes: ${status.giftCodeBoostCount}"
        }
        if (status.premiumMemberCount > 0) {
            val percent =
                String.format(
                    java.util.Locale.US,
                    "%.1f",
                    status.premiumMemberPercentage,
                )
            lines +=
                "Premium members: ${status.premiumMemberCount} ($percent%)"
        }
        status.prepaidGiveaways.forEach { prepaid ->
            val winners =
                if (prepaid.winnerCount == 1) {
                    "1 winner"
                } else {
                    "${prepaid.winnerCount} winners"
                }
            lines +=
                "🎁 Prepaid giveaway: $winners × " +
                prizeLabel(prepaid.monthCount, prepaid.starCount) +
                " (${prepaid.boostCount} boosts)"
        }
        if (status.boostUrl.isNotBlank()) {
            lines += "Boost link: ${status.boostUrl}"
        }
        return lines
    }

    /** "3 months", "14 days", or both when TDLib sends both. */
    private fun premiumDurationLabel(
        monthCount: Int,
        dayCount: Int,
    ): String {
        val parts =
            listOf(
                when {
                    monthCount == 1 -> "1 month"
                    monthCount > 1 -> "$monthCount months"
                    else -> ""
                },
                when {
                    dayCount == 1 -> "1 day"
                    dayCount > 1 -> "$dayCount days"
                    else -> ""
                },
            ).filter { it.isNotBlank() }
        return if (parts.isEmpty()) "Premium" else parts.joinToString(", ")
    }
}

/** " — winners picked yyyy-MM-dd" (UTC), or "" when unset. */
private fun pickedLabel(selectionDate: Int): String =
    if (selectionDate > 0) {
        " — winners picked " +
            java.text.SimpleDateFormat(
                "yyyy-MM-dd",
                java.util.Locale.US,
            ).apply {
                timeZone =
                    java.util.TimeZone.getTimeZone("UTC")
            }.format(
                java.util.Date(selectionDate * 1000L),
            )
    } else {
        ""
    }

/** "also in N other chat(s)", or "" when single-chat. */
private fun otherChatsLabel(additionalChatCount: Int): String =
    when {
        additionalChatCount == 1 -> "also in 1 other chat"
        additionalChatCount > 1 -> "also in $additionalChatCount other chats"
        else -> ""
    }

/**
 * "countries: US, CA" (capped at three codes plus a
 * "+N" tail), or "" when entry is open everywhere.
 * Input is the comma-joined form PollCountryCodesLabel
 * encodes; raw chat IDs are never carried here.
 */
private fun countriesLabel(encoded: String): String {
    val codes =
        encoded.split(",").map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }.distinct()
    if (codes.isEmpty()) return ""
    val shown = codes.take(3).joinToString(", ")
    val extra = codes.size - 3
    return if (extra > 0) "countries: $shown +$extra" else "countries: $shown"
}
