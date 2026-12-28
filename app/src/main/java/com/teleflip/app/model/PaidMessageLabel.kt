package com.teleflip.app.model

import com.teleflip.app.R

object PaidMessageLabel {
    fun metaSuffix(paidMessageStarCount: Long): UiText? =
        if (paidMessageStarCount <= 0L) {
            null
        } else {
            UiText.resource(
                R.string.label_paid_message_meta,
                paidMessageStarCount,
            )
        }

    fun contentDescription(paidMessageStarCount: Long): UiText? =
        if (paidMessageStarCount <= 0L) {
            null
        } else {
            UiText.plural(
                R.plurals.label_paid_message_cd,
                paidMessageStarCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                paidMessageStarCount,
            )
        }
}
