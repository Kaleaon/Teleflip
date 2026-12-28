package com.teleflip.app.model

import com.teleflip.app.R

object AdministratorCountLabel {
    fun metaSuffix(administratorCount: Int): UiText? = contentDescription(administratorCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(administratorCount: Int): UiText? =
        if (administratorCount <= 1) {
            null
        } else {
            UiText.plural(R.plurals.label_administrator_count, administratorCount, administratorCount)
        }
}
