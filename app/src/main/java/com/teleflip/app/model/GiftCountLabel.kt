package com.teleflip.app.model

import com.teleflip.app.R

object GiftCountLabel {
    fun metaSuffix(giftCount: Int): UiText? = contentDescription(giftCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(giftCount: Int): UiText? = if (giftCount <= 0) null else UiText.plural(R.plurals.label_profile_gifts, giftCount, giftCount)
}
