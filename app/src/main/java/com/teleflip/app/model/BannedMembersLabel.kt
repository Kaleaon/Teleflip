package com.teleflip.app.model

import com.teleflip.app.R

object BannedMembersLabel {
    fun metaSuffix(bannedCount: Int): UiText? = contentDescription(bannedCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(bannedCount: Int): UiText? = if (bannedCount <= 0) null else UiText.plural(R.plurals.label_banned_members, bannedCount, bannedCount)
}
