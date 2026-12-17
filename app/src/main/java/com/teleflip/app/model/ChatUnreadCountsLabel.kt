package com.teleflip.app.model

/**
 * Display label for a chat's unread mention / reaction /
 * poll-vote counts. TDLib carries them on `TdApi.Chat`
 * (`unreadMentionCount`, `unreadReactionCount`,
 * `unreadPollVoteCount`) and keeps them live with the
 * matching `UpdateChatUnread*` updates; they were dropped
 * everywhere, so a group chat where the user was @-mentioned
 * (or a poll they created got votes) looked like any other
 * unread chat in the list. Display only: rendering this
 * label never marks anything read — that still happens only
 * when the chat is actually opened.
 */
object ChatUnreadCountsLabel {
    /** True when any of the three counts is positive. */
    fun hasAny(
        unreadMentionCount: Int,
        unreadReactionCount: Int,
        unreadPollVoteCount: Int,
    ): Boolean = unreadMentionCount > 0 || unreadReactionCount > 0 || unreadPollVoteCount > 0

    /**
     * Meta-line suffix appended after the chat-list time,
     * e.g. " · @2 · 1 reaction · 2 poll votes" — or null
     * when all three counts are zero.
     */
    fun metaSuffix(
        unreadMentionCount: Int,
        unreadReactionCount: Int,
        unreadPollVoteCount: Int,
    ): String? {
        val parts = mutableListOf<String>()
        if (unreadMentionCount > 0) parts += "@$unreadMentionCount"
        if (unreadReactionCount == 1) {
            parts += "1 reaction"
        } else if (unreadReactionCount > 1) {
            parts += "$unreadReactionCount reactions"
        }
        if (unreadPollVoteCount == 1) {
            parts += "1 poll vote"
        } else if (unreadPollVoteCount > 1) {
            parts += "$unreadPollVoteCount poll votes"
        }
        return if (parts.isEmpty()) null else parts.joinToString(separator = " · ", prefix = " · ")
    }

    /** Spoken form for accessibility, or null if all zero. */
    fun contentDescription(
        unreadMentionCount: Int,
        unreadReactionCount: Int,
        unreadPollVoteCount: Int,
    ): String? {
        val parts = mutableListOf<String>()
        if (unreadMentionCount == 1) {
            parts += "1 unread mention"
        } else if (unreadMentionCount > 1) {
            parts += "$unreadMentionCount unread mentions"
        }
        if (unreadReactionCount == 1) {
            parts += "1 unread reaction"
        } else if (unreadReactionCount > 1) {
            parts += "$unreadReactionCount unread reactions"
        }
        if (unreadPollVoteCount == 1) {
            parts += "1 unread poll vote"
        } else if (unreadPollVoteCount > 1) {
            parts += "$unreadPollVoteCount unread poll votes"
        }
        return if (parts.isEmpty()) null else parts.joinToString(separator = ", ")
    }
}
