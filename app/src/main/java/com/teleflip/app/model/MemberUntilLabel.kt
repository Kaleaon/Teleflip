package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

/**
 * Display label for a group/channel
 * where Joe's own membership ends
 * (slice 516). `TdApi
 * .ChatMemberStatusMember
 * .memberUntilDate` was read
 * nowhere -- both status folds kept
 * only creator/administrator, so a
 * paid membership about to lapse
 * looked exactly like a permanent
 * one. Positive-only: unknown, not
 * a plain member, no end date, or
 * an end already past renders
 * nothing, so the label counts down
 * instead of going stale in the
 * cache. Display only; rendering it
 * never marks anything read.
 */
object MemberUntilLabel {
    /** Membership end epoch seconds, else 0. */
    fun untilOf(status: TdApi.ChatMemberStatus?): Int = ((status as? TdApi.ChatMemberStatusMember)?.memberUntilDate ?: 0).coerceAtLeast(0)

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        myMemberUntilDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(myMemberUntilDate, nowSeconds)?.let { " · your membership ends $it" }

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(
        myMemberUntilDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String? = remaining(myMemberUntilDate, nowSeconds)?.let { "your membership ends $it" }

    private fun remaining(
        memberUntilDate: Int,
        nowSeconds: Long,
    ): String? {
        val seconds = memberUntilDate.toLong() - nowSeconds
        return when {
            memberUntilDate <= 0 || seconds <= 0L -> null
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
