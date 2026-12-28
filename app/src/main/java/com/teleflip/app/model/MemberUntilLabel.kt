package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

object MemberUntilLabel {
    fun untilOf(status: TdApi.ChatMemberStatus?): Int = ((status as? TdApi.ChatMemberStatusMember)?.memberUntilDate ?: 0).coerceAtLeast(0)

    fun metaSuffix(
        myMemberUntilDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): UiText? = remaining(myMemberUntilDate, nowSeconds)?.let { UiText.resource(R.string.label_member_until_meta, it) }

    fun contentDescription(
        myMemberUntilDate: Int,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): UiText? = remaining(myMemberUntilDate, nowSeconds)?.let { UiText.resource(R.string.label_member_until_cd, it) }

    private fun remaining(
        memberUntilDate: Int,
        nowSeconds: Long,
    ): UiText? {
        val seconds = memberUntilDate.toLong() - nowSeconds
        return when {
            memberUntilDate <= 0 || seconds <= 0L -> null
            seconds < 3600L -> inDuration(ceilDiv(seconds, 60L), R.plurals.label_duration_minutes)
            seconds < 86400L -> inDuration(ceilDiv(seconds, 3600L), R.plurals.label_duration_hours)
            else -> inDuration(ceilDiv(seconds, 86400L), R.plurals.label_duration_days)
        }
    }

    private fun ceilDiv(
        value: Long,
        divisor: Long,
    ): Long = (value + divisor - 1L) / divisor

    private fun inDuration(
        count: Long,
        pluralRes: Int,
    ): UiText =
        UiText.resource(
            R.string.label_duration_in,
            UiText.plural(pluralRes, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), count),
        )
}
