package com.teleflip.app.model

import com.teleflip.app.R

object SenderBoostLabel {
    fun metaSuffix(senderBoostCount: Int): UiText? = if (senderBoostCount <= 0) null else UiText.resource(R.string.label_sender_boost_meta, senderBoostCount)

    fun contentDescription(senderBoostCount: Int): UiText? =
        if (senderBoostCount <= 0) {
            null
        } else {
            UiText.plural(
                R.plurals.label_sender_boost_cd,
                senderBoostCount,
                senderBoostCount,
            )
        }
}
