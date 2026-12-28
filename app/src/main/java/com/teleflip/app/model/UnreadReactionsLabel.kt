package com.teleflip.app.model

import com.teleflip.app.R

object UnreadReactionsLabel {
    fun metaSuffix(unreadReactionCount: Int): UiText? =
        if (unreadReactionCount <= 0) {
            null
        } else {
            UiText.plural(R.plurals.label_unread_reactions_meta, unreadReactionCount, unreadReactionCount)
        }

    fun contentDescription(unreadReactionCount: Int): UiText? =
        if (unreadReactionCount <= 0) {
            null
        } else {
            UiText.plural(R.plurals.label_unread_reactions_cd, unreadReactionCount, unreadReactionCount)
        }
}
