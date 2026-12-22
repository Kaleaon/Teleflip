package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

/**
 * Display label for a group/channel
 * whose primary invite link expires
 * (slice 513). `TdApi.ChatInviteLink`
 * `.expirationDate` was dropped by
 * both full-info folds -- slices 483
 * and 512 kept only that a primary
 * link exists and whether it is paid,
 * so a link that stops working next
 * week looked exactly like a permanent
 * one, and a flip-phone user sharing
 * it had no cue it would die. Only
 * the expiry is kept -- the link text
 * is never stored. Positive-only:
 * unknown, no link, no expiry, or an
 * expiry already past renders
 * nothing, so the label counts down
 * instead of going stale in the
 * cache. Display only; rendering it
 * never marks anything read, fetches
 * a link, or opens one.
 */
object InviteLinkExpiryLabel {
    /** Expiry epoch seconds of a usable link, else 0. */
    fun expiryOf(link: TdApi.ChatInviteLink?): Int =
        if (PrimaryInviteLinkLabel.present(link) && (link?.expirationDate ?: 0) > 0) {
            link?.expirationDate ?: 0
        } else {
            0
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        inviteLinkExpirationDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(inviteLinkExpirationDate, nowSeconds)?.let { " · invite link expires $it" }

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(
        inviteLinkExpirationDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(inviteLinkExpirationDate, nowSeconds)?.let { "invite link expires $it" }

    private fun remaining(
        expirationDate: Int,
        nowSeconds: Long,
    ): String? {
        val seconds = expirationDate.toLong() - nowSeconds
        return when {
            expirationDate <= 0 || seconds <= 0L -> null
            seconds < 3600L -> "in ${unit(ceilDiv(seconds, 60L), "minute")}"
            seconds < 86400L -> "in ${unit(ceilDiv(seconds, 3600L), "hour")}"
            else -> "in ${unit(ceilDiv(seconds, 86400L), "day")}"
        }
    }

    private fun ceilDiv(
        value: Long,
        divisor: Long,
    ): Long = (value + divisor - 1L) / divisor

    private fun unit(
        count: Long,
        name: String,
    ): String = if (count == 1L) "1 $name" else "$count ${name}s"
}
