package com.teleflip.app.model

import com.teleflip.app.R

object PaidMessagesLabel {
    fun metaSuffix(paidMessageStarCount: Long): UiText? =
        if (paidMessageStarCount <= 0L) {
            null
        } else {
            UiText.plural(
                R.plurals.label_paid_messages_meta,
                paidMessageStarCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                paidMessageStarCount,
            )
        }

    fun contentDescription(paidMessageStarCount: Long): UiText? =
        if (paidMessageStarCount <= 0L) {
            null
        } else {
            UiText.plural(
                R.plurals.label_paid_messages_cd,
                paidMessageStarCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                paidMessageStarCount,
            )
        }

    fun incomingMetaSuffix(incomingPaidMessageStarCount: Long): UiText? =
        if (incomingPaidMessageStarCount <= 0L) {
            null
        } else {
            UiText.plural(
                R.plurals.label_paid_messages_incoming_meta,
                incomingPaidMessageStarCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                incomingPaidMessageStarCount,
            )
        }

    fun incomingContentDescription(incomingPaidMessageStarCount: Long): UiText? =
        if (incomingPaidMessageStarCount <= 0L) {
            null
        } else {
            UiText.plural(
                R.plurals.label_paid_messages_incoming_cd,
                incomingPaidMessageStarCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                incomingPaidMessageStarCount,
            )
        }
}
