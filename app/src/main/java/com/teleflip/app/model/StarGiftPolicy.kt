// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure formatting, eligibility gating, confirmation copy, and TDLib error
 * mapping for Telegram Star Gifts. Free of Android and TDLib imports so all
 * behaviors are JVM unit-testable.
 */
object StarGiftPolicy {
    const val PAGE_SIZE = 9
    const val MAX_NOTE_LENGTH = 128

    data class GiftMessageSummary(
        val emoji: String = "",
        val starCount: Long = 0L,
        val noteText: String = "",
        val isUpgraded: Boolean = false,
        val uniqueNumber: Int = 0,
        val isSaved: Boolean = false,
        val wasConverted: Boolean = false,
        val wasRefunded: Boolean = false,
        val isPrivate: Boolean = false,
        val canBeUpgraded: Boolean = false,
    )

    data class UpgradedGiftMessageSummary(
        val title: String = "",
        val name: String = "",
        val emoji: String = "",
        val uniqueNumber: Int = 0,
        val noteText: String = "",
        val isSaved: Boolean = false,
        val isPrivate: Boolean = false,
        val wasTransferred: Boolean = false,
    )

    data class ReceivedGiftSummary(
        val receivedGiftId: String = "",
        val senderLabel: String = "",
        val senderUserId: Long = 0L,
        val senderChatId: Long = 0L,
        val emoji: String = "",
        val title: String = "",
        val starCount: Long = 0L,
        val sellStarCount: Long = 0L,
        val upgradeStarCount: Long = 0L,
        val prepaidUpgradeStarCount: Long = 0L,
        val isUpgraded: Boolean = false,
        val uniqueNumber: Int = 0,
        val isSaved: Boolean = false,
        val isPinned: Boolean = false,
        val isPrivate: Boolean = false,
        val canBeUpgraded: Boolean = false,
        val wasConverted: Boolean = false,
        val wasRefunded: Boolean = false,
        val date: Int = 0,
        val noteText: String = "",
        val modelName: String = "",
        val symbolName: String = "",
        val backdropName: String = "",
    )

    data class AvailableGiftSummary(
        val giftId: Long,
        val emoji: String = "",
        val title: String = "",
        val starCount: Long = 0L,
        val remainingCount: Int = 0,
        val totalCount: Int = 0,
        val isPremium: Boolean = false,
        val isForBirthday: Boolean = false,
        val upgradeStarCount: Long = 0L,
    )

    data class GiftEligibility(
        val canToggleSave: Boolean,
        val canTogglePin: Boolean,
        val canConvert: Boolean,
        val convertStarCount: Long,
        val canUpgrade: Boolean,
        val upgradeStarCount: Long,
        val canSendBack: Boolean,
    )

    /** Format a chat timeline label for a regular [TdApi.MessageGift]. */
    fun messageGiftLabel(summary: GiftMessageSummary): String {
        val icon = summary.emoji.trim().ifEmpty { "🎁" }
        val base =
            when {
                summary.isUpgraded && summary.uniqueNumber > 0 ->
                    "$icon [Upgraded Star Gift #${summary.uniqueNumber}]"
                summary.isUpgraded ->
                    "$icon [Upgraded Star Gift]"
                summary.starCount > 0L ->
                    "$icon [Star Gift: ${starAmountText(summary.starCount)}]"
                else ->
                    "$icon [Star Gift]"
            }
        val flags =
            buildList {
                if (summary.wasRefunded) add("Refunded")
                if (summary.wasConverted) add("Converted")
                if (summary.isSaved) add("Saved")
                if (summary.isPrivate) add("Private")
                if (!summary.isUpgraded && summary.canBeUpgraded) add("Upgradable")
            }
        val note = summary.noteText.trim()
        return joinLabelParts(base, flags, note)
    }

    /** Format a chat timeline label for an upgraded [TdApi.MessageUpgradedGift]. */
    fun upgradedGiftLabel(summary: UpgradedGiftMessageSummary): String {
        val icon = summary.emoji.trim().ifEmpty { "🎁" }
        val namePart =
            summary.title.trim()
                .ifEmpty { summary.name.trim() }
                .ifEmpty { "Upgraded Star Gift" }
        val numSuffix = if (summary.uniqueNumber > 0) " #${summary.uniqueNumber}" else ""
        val base = "$icon [$namePart$numSuffix]"
        val flags =
            buildList {
                if (summary.isSaved) add("Saved")
                if (summary.isPrivate) add("Private")
                if (summary.wasTransferred) add("Transferred")
            }
        val note = summary.noteText.trim()
        return joinLabelParts(base, flags, note)
    }

    /** Format a single keypad list row in the paginated received gifts browser. */
    fun receivedGiftRowLabel(summary: ReceivedGiftSummary): String {
        val icon = summary.emoji.trim().ifEmpty { "🎁" }
        val headline =
            when {
                summary.isUpgraded && summary.title.isNotBlank() && summary.uniqueNumber > 0 ->
                    "${summary.title.trim()} #${summary.uniqueNumber}"
                summary.isUpgraded && summary.uniqueNumber > 0 ->
                    "Upgraded Gift #${summary.uniqueNumber}"
                summary.isUpgraded ->
                    summary.title.trim().ifEmpty { "Upgraded Gift" }
                summary.starCount > 0L ->
                    starAmountText(summary.starCount)
                else ->
                    "Star Gift"
            }
        val sender = summary.senderLabel.trim()
        val fromPart = if (sender.isNotEmpty()) "from $sender" else "anonymous"
        val tags =
            buildList {
                if (summary.isPinned) add("Pinned")
                if (summary.isSaved) add("Saved") else add("Hidden")
            }.joinToString(" • ")
        return "$icon $headline ($fromPart) • $tags"
    }

    /** Format the compact summary card header for the Received Gift action menu. */
    fun giftSummaryHeader(summary: ReceivedGiftSummary): String {
        val sender = summary.senderLabel.trim()
        val fromLine = if (sender.isNotEmpty()) "From $sender" else "From Anonymous"
        val lines = mutableListOf(fromLine)
        summaryMetaLine(summary)?.let { lines.add(it) }
        summaryTraitsLine(summary)?.let { lines.add(it) }
        summary.noteText.trim().takeIf { it.isNotEmpty() }?.let { lines.add(it) }
        return lines.joinToString("\n")
    }

    /** Compute which management actions are eligible for a received gift. */
    fun eligibility(
        summary: ReceivedGiftSummary,
        isOwner: Boolean = true,
    ): GiftEligibility {
        val manageable =
            isOwner &&
                summary.receivedGiftId.isNotBlank() &&
                !summary.wasConverted &&
                !summary.wasRefunded
        val canConvert = manageable && !summary.isUpgraded && summary.sellStarCount > 0L
        val canUpgrade = manageable && !summary.isUpgraded && summary.canBeUpgraded
        val upgradeCost =
            if (summary.prepaidUpgradeStarCount > 0L) {
                0L
            } else {
                summary.upgradeStarCount.coerceAtLeast(0L)
            }
        val canSendBack = summary.senderUserId > 0L || summary.senderChatId != 0L
        return GiftEligibility(
            canToggleSave = manageable,
            canTogglePin = manageable,
            canConvert = canConvert,
            convertStarCount = if (canConvert) summary.sellStarCount else 0L,
            canUpgrade = canUpgrade,
            upgradeStarCount = if (canUpgrade) upgradeCost else 0L,
            canSendBack = canSendBack,
        )
    }

    /** Format an available catalog gift row for the send flow. */
    fun availableGiftRowLabel(summary: AvailableGiftSummary): String {
        val icon = summary.emoji.trim().ifEmpty { "🎁" }
        val name = summary.title.trim().ifEmpty { "Star Gift" }
        val price = starAmountText(summary.starCount)
        val badges =
            buildList {
                if (summary.totalCount > 0) add("${summary.remainingCount}/${summary.totalCount} left")
                if (summary.isPremium) add("Premium")
                if (summary.isForBirthday) add("Birthday")
                if (summary.upgradeStarCount > 0L) add("Upgradable")
            }
        val suffix = if (badges.isNotEmpty()) " • ${badges.joinToString(" • ")}" else ""
        return "$icon $name — ⭐ $price$suffix"
    }

    /** Confirmation prompt body before calling SellGift (convert to Stars). */
    fun confirmConvertMessage(summary: ReceivedGiftSummary): String {
        val amount = starAmountText(summary.sellStarCount)
        return "Convert this Star Gift into $amount? This cannot be undone and the gift will be removed from your profile."
    }

    /** Confirmation prompt body before calling UpgradeGift. */
    fun confirmUpgradeMessage(summary: ReceivedGiftSummary): String {
        val cost =
            if (summary.prepaidUpgradeStarCount > 0L) {
                0L
            } else {
                summary.upgradeStarCount.coerceAtLeast(0L)
            }
        return if (cost > 0L) {
            "Upgrade this Star Gift to a unique collectible for ${starAmountText(cost)}?"
        } else {
            "Upgrade this Star Gift to a unique collectible at no extra Star cost?"
        }
    }

    /** Confirmation prompt body before calling SendGift. */
    fun confirmSendMessage(
        recipientName: String,
        gift: AvailableGiftSummary,
        note: String,
        isPrivate: Boolean,
    ): String {
        val target = recipientName.trim().ifEmpty { "this recipient" }
        val giftName = gift.title.trim().ifEmpty { "Star Gift" }
        val icon = gift.emoji.trim().ifEmpty { "🎁" }
        val lines = mutableListOf("Send $icon $giftName to $target for ${starAmountText(gift.starCount)}?")
        val trimmedNote = note.trim()
        if (trimmedNote.isNotEmpty()) {
            lines.add("Note: \"$trimmedNote\"")
        }
        if (isPrivate) {
            lines.add("Visibility: Hide your name on their profile")
        }
        return lines.joinToString("\n")
    }

    /** Map TDLib Star Gift errors to readable messages while preserving raw error details. */
    fun formatError(rawError: String?): String {
        val trimmed = rawError?.trim().orEmpty()
        val upper = trimmed.uppercase(Locale.US)
        return when {
            StarsPaymentErrorMatcher.isInsufficientStarsError(trimmed) ->
                StarsPaymentErrorMatcher.INSUFFICIENT_STARS_MESSAGE
            upper.contains("STARGIFT_ALREADY_CONVERTED") ->
                "This gift was already converted to Stars ($trimmed)."
            upper.contains("STARGIFT_ALREADY_UPGRADED") ->
                "This gift has already been upgraded ($trimmed)."
            upper.contains("STARGIFT_UPGRADE_UNAVAILABLE") ->
                "This gift cannot be upgraded right now ($trimmed)."
            upper.contains("STARGIFT_CONVERT_TOO_OLD") ->
                "This gift is too old to convert to Stars ($trimmed)."
            upper.contains("STARGIFT_USAGE_LIMITED") || upper.contains("STARGIFT_USER_USAGE_LIMITED") ->
                "This limited gift is sold out or reached its purchase limit ($trimmed)."
            upper.contains("STARGIFT_NOT_FOUND") || upper.contains("GIFT_NOT_FOUND") ->
                "This Star Gift could not be found ($trimmed)."
            upper.contains("PREMIUM_ACCOUNT_REQUIRED") ->
                "Telegram Premium is required for this Star Gift ($trimmed)."
            upper.contains("USER_GIFT_UNAVAILABLE") ->
                "This recipient does not accept Star Gifts ($trimmed)."
            else -> TdlibErrorPolicy.formatUserError(0, trimmed, "Could not complete Star Gift request.")
        }
    }
}

private fun starAmountText(stars: Long): String = if (stars == 1L) "1 Star" else "$stars Stars"

private fun joinLabelParts(
    base: String,
    flags: List<String>,
    note: String,
): String {
    val withFlags = if (flags.isNotEmpty()) "$base (${flags.joinToString(", ")})" else base
    return if (note.isNotEmpty()) "$withFlags • $note" else withFlags
}

private fun formatUtcDate(epochSeconds: Int): String? {
    if (epochSeconds <= 0) return null
    val format =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    return format.format(Date(epochSeconds * 1000L))
}

private fun summaryMetaLine(summary: StarGiftPolicy.ReceivedGiftSummary): String? {
    val parts =
        buildList {
            summaryValueTag(summary)?.let { add(it) }
            if (summary.wasRefunded) add("Refunded")
            if (summary.wasConverted) add("Converted")
            if (!summary.wasConverted && !summary.wasRefunded) {
                add(if (summary.isSaved) "Saved" else "Hidden")
                if (summary.isPinned) add("Pinned")
            }
            if (summary.isPrivate) add("Private")
            formatUtcDate(summary.date)?.let { add(it) }
        }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
}

private fun summaryValueTag(summary: StarGiftPolicy.ReceivedGiftSummary): String? =
    when {
        summary.isUpgraded -> {
            val base = summary.title.trim().ifEmpty { "Upgraded" }
            if (summary.uniqueNumber > 0) "$base #${summary.uniqueNumber}" else base
        }
        summary.starCount > 0L -> starAmountText(summary.starCount)
        else -> null
    }

private fun summaryTraitsLine(summary: StarGiftPolicy.ReceivedGiftSummary): String? {
    val traits =
        listOfNotNull(
            summary.modelName.trim().takeIf { it.isNotEmpty() }?.let { "Model: $it" },
            summary.symbolName.trim().takeIf { it.isNotEmpty() }?.let { "Symbol: $it" },
            summary.backdropName.trim().takeIf { it.isNotEmpty() }?.let { "Backdrop: $it" },
        )
    return traits.takeIf { it.isNotEmpty() }?.joinToString(" • ")
}
