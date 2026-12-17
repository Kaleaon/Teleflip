package com.teleflip.app.model

/**
 * Display label for reactions on this message that the
 * signed-in user has not seen yet. TDLib carries them in
 * `Message.unreadReactions`; the count was dropped
 * everywhere, so a new reaction on an older message was
 * invisible until the reaction row was inspected.
 * Display only, never marks anything read.
 */
object UnreadReactionsLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · 2 new reactions" — or null when there are no
     * unread reactions.
     */
    fun metaSuffix(unreadReactionCount: Int): String? =
        when {
            unreadReactionCount <= 0 -> null
            unreadReactionCount == 1 -> " · 1 new reaction"
            else -> " · $unreadReactionCount new reactions"
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(unreadReactionCount: Int): String? =
        when {
            unreadReactionCount <= 0 -> null
            unreadReactionCount == 1 -> "1 unread reaction"
            else -> "$unreadReactionCount unread reactions"
        }
}
