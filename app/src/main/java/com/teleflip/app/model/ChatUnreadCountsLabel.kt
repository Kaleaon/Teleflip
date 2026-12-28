package com.teleflip.app.model

import com.teleflip.app.R

object ChatUnreadCountsLabel {
    fun hasAny(
        unreadMentionCount: Int,
        unreadReactionCount: Int,
        unreadPollVoteCount: Int,
    ): Boolean = unreadMentionCount > 0 || unreadReactionCount > 0 || unreadPollVoteCount > 0

    fun metaSuffix(
        unreadMentionCount: Int,
        unreadReactionCount: Int,
        unreadPollVoteCount: Int,
    ): UiText? {
        val parts = mutableListOf<UiText>()
        if (unreadMentionCount > 0) {
            parts += UiText.resource(R.string.label_unread_mention_short, unreadMentionCount)
        }
        if (unreadReactionCount > 0) {
            parts += UiText.plural(R.plurals.label_unread_reactions_short, unreadReactionCount, unreadReactionCount)
        }
        if (unreadPollVoteCount > 0) {
            parts += UiText.plural(R.plurals.label_unread_poll_votes_short, unreadPollVoteCount, unreadPollVoteCount)
        }
        if (parts.isEmpty()) return null
        return UiText.resource(
            R.string.label_meta_suffix,
            UiText.joined(parts, UiText.resource(R.string.label_dot_separator)),
        )
    }

    fun contentDescription(
        unreadMentionCount: Int,
        unreadReactionCount: Int,
        unreadPollVoteCount: Int,
    ): UiText? {
        val parts = mutableListOf<UiText>()
        if (unreadMentionCount > 0) {
            parts += UiText.plural(R.plurals.label_unread_mentions_cd, unreadMentionCount, unreadMentionCount)
        }
        if (unreadReactionCount > 0) {
            parts += UiText.plural(R.plurals.label_unread_reactions_cd, unreadReactionCount, unreadReactionCount)
        }
        if (unreadPollVoteCount > 0) {
            parts += UiText.plural(R.plurals.label_unread_poll_votes_cd, unreadPollVoteCount, unreadPollVoteCount)
        }
        if (parts.isEmpty()) return null
        return UiText.joined(parts, UiText.resource(R.string.label_list_separator))
    }
}
