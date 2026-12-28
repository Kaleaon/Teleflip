package com.teleflip.app.model

import com.teleflip.app.R

object GroupsInCommonLabel {
    fun metaSuffix(groupInCommonCount: Int): UiText? = contentDescription(groupInCommonCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(groupInCommonCount: Int): UiText? =
        if (groupInCommonCount <= 0) {
            null
        } else {
            UiText.plural(R.plurals.label_groups_in_common, groupInCommonCount, groupInCommonCount)
        }
}
