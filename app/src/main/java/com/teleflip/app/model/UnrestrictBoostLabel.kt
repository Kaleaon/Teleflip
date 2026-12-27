package com.teleflip.app.model

import com.teleflip.app.R

object UnrestrictBoostLabel {
    fun metaSuffix(unrestrictBoostCount: Int): UiText? = contentDescription(unrestrictBoostCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(unrestrictBoostCount: Int): UiText? =
        if (unrestrictBoostCount <= 0) {
            null
        } else {
            UiText.plural(R.plurals.label_unrestrict_boost, unrestrictBoostCount, unrestrictBoostCount)
        }
}
