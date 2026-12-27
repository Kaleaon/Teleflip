package com.teleflip.app.model

import com.teleflip.app.R

object MemberCountLabel {
    fun metaSuffix(memberCount: Int): UiText? = contentDescription(memberCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(memberCount: Int): UiText? = if (memberCount <= 0) null else UiText.plural(R.plurals.label_member_count, memberCount, memberCount)
}
