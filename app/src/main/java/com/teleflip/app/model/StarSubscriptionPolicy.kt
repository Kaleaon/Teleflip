// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure formatting and state helpers for Telegram Star channel subscriptions
 * and paid invite link checkout. Kept Android-free for fast JVM testing.
 */
object StarSubscriptionPolicy {
    const val DEFAULT_PERIOD_SECONDS = 2_592_000
    const val QUOTE_EXPIRY_MS = 300_000L
    private const val SECONDS_PER_DAY = 86_400
    private const val MONTH_MIN_DAYS = 28
    private const val MONTH_MAX_DAYS = 31
    private const val MAX_DESCRIPTION_LENGTH = 120

    enum class Status(val label: String) {
        ACTIVE("Active"),
        EXPIRING("Expiring"),
        CANCELED("Canceled"),
        EXPIRED("Expired"),
    }

    fun formatPricing(
        starCount: Long,
        periodSeconds: Int = DEFAULT_PERIOD_SECONDS,
        compact: Boolean = false,
    ): String {
        val effective = if (periodSeconds > 0) periodSeconds else DEFAULT_PERIOD_SECONDS
        val days = (effective / SECONDS_PER_DAY).coerceAtLeast(1)
        val unit =
            when {
                days in MONTH_MIN_DAYS..MONTH_MAX_DAYS -> if (compact) "mo" else "month"
                days == 1 -> if (compact) "d" else "day"
                else -> if (compact) "${days}d" else "$days days"
            }
        return if (compact) {
            "$starCount★/$unit"
        } else {
            val starWord = if (starCount == 1L) "Star" else "Stars"
            "$starCount $starWord / $unit"
        }
    }

    fun invitePreviewBody(
        memberCount: Int,
        description: String?,
        priceLine: String,
    ): String {
        val parts = mutableListOf("$memberCount ${if (memberCount == 1) "member" else "members"}")
        val trimmedDesc = description.orEmpty().trim()
        if (trimmedDesc.isNotEmpty()) {
            parts.add(trimmedDesc.take(MAX_DESCRIPTION_LENGTH))
        }
        parts.add(priceLine)
        return parts.joinToString("\n")
    }

    fun statusOf(
        subscription: TdApi.StarSubscription,
        nowMillis: Long = System.currentTimeMillis(),
    ): Status {
        val expirationMillis = subscription.expirationDate.toLong() * 1000L
        return when {
            expirationMillis in 1..nowMillis -> Status.EXPIRED
            subscription.isCanceled -> Status.CANCELED
            subscription.isExpiring -> Status.EXPIRING
            else -> Status.ACTIVE
        }
    }

    fun formatDate(
        epochSeconds: Int,
        locale: Locale = Locale.getDefault(),
    ): String {
        if (epochSeconds <= 0) return "Unknown date"
        return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(epochSeconds.toLong() * 1000L))
    }

    fun subscriptionRowLabel(
        title: String,
        subscription: TdApi.StarSubscription,
        nowMillis: Long = System.currentTimeMillis(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val status = statusOf(subscription, nowMillis)
        val price =
            subscription.pricing?.let { formatPricing(it.starCount, it.period, compact = true) }
                ?: "Stars"
        val datePrefix =
            when (status) {
                Status.ACTIVE, Status.EXPIRING -> "Renews"
                Status.CANCELED -> "Ends"
                Status.EXPIRED -> "Ended"
            }
        val dateText = formatDate(subscription.expirationDate, locale)
        return "$title • ${status.label} • $price • $datePrefix $dateText"
    }

    fun subscriptionDetailHeader(
        title: String,
        subscription: TdApi.StarSubscription,
        nowMillis: Long = System.currentTimeMillis(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val status = statusOf(subscription, nowMillis)
        val price =
            subscription.pricing?.let { formatPricing(it.starCount, it.period) }
                ?: "Telegram Stars"
        val datePrefix =
            when (status) {
                Status.ACTIVE, Status.EXPIRING -> "Renews on"
                Status.CANCELED -> "Access ends on"
                Status.EXPIRED -> "Expired on"
            }
        val dateText = formatDate(subscription.expirationDate, locale)
        return "$title\n${status.label} • $price\n$datePrefix $dateText"
    }

    fun canCancelRenewal(
        subscription: TdApi.StarSubscription,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val canceledByBot = (subscription.type as? TdApi.StarSubscriptionTypeBot)?.isCanceledByBot == true
        return !subscription.isCanceled && !canceledByBot && statusOf(subscription, nowMillis) != Status.EXPIRED
    }

    fun canResumeRenewal(
        subscription: TdApi.StarSubscription,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val canceledByBot = (subscription.type as? TdApi.StarSubscriptionTypeBot)?.isCanceledByBot == true
        return subscription.isCanceled && !canceledByBot && statusOf(subscription, nowMillis) != Status.EXPIRED
    }

    fun canRejoinChannel(subscription: TdApi.StarSubscription): Boolean = (subscription.type as? TdApi.StarSubscriptionTypeChannel)?.canReuse == true

    fun plainCheckoutError(rawMessage: String?): String {
        val msg = rawMessage.orEmpty().trim()
        return when {
            msg.contains("BALANCE_TOO_LOW", ignoreCase = true) ->
                "Insufficient Telegram Stars balance. Payment was not completed."
            msg.contains("FORM_SUBMIT_DUPLICATE", ignoreCase = true) ->
                "This payment was already submitted."
            msg.isNotEmpty() -> msg
            else -> "Payment was not completed. Check your Stars balance and try again."
        }
    }
}
