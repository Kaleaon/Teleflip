package com.teleflip.app.model

import com.teleflip.app.R

object RestrictedMembersLabel {
    fun metaSuffix(restrictedCount: Int): UiText? = contentDescription(restrictedCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(restrictedCount: Int): UiText? =
        if (restrictedCount <= 0) {
            null
        } else {
            UiText.plural(
                R.plurals.label_restricted_members,
                restrictedCount,
                restrictedCount,
            )
        }
}
