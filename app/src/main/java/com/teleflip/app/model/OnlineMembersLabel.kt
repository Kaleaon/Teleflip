package com.teleflip.app.model

import com.teleflip.app.R

object OnlineMembersLabel {
    fun metaSuffix(count: Int): UiText? = if (count <= 0) null else UiText.resource(R.string.label_online_members_meta, count)

    fun contentDescription(count: Int): UiText? = if (count <= 0) null else UiText.plural(R.plurals.label_online_members_cd, count, count)
}
