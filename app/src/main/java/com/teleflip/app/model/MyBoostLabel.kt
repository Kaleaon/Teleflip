package com.teleflip.app.model

import com.teleflip.app.R

object MyBoostLabel {
    fun metaSuffix(myBoostCount: Int): UiText? = contentDescription(myBoostCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(myBoostCount: Int): UiText? = if (myBoostCount <= 0) null else UiText.plural(R.plurals.label_my_boosts, myBoostCount, myBoostCount)
}
