package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for unread votes on a poll the user created.
 * TDLib carries it in `Message.containsUnreadPollVotes`; it
 * was dropped everywhere, so a poll with new votes looked
 * like any other message while scrolling with the D-pad.
 * Display only: rendering this label never marks anything
 * read — that still happens only when the chat is opened.
 */
object UnreadPollVotesLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · new poll votes" — or null when there are no
     * unread votes on this poll.
     */
    fun metaSuffix(containsUnreadPollVotes: Boolean): UiText? =
        if (containsUnreadPollVotes) {
            UiText.resource(R.string.label_unread_poll_votes_new_poll_votes)
        } else {
            null
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(containsUnreadPollVotes: Boolean): UiText? =
        if (containsUnreadPollVotes) {
            UiText.resource(R.string.label_unread_poll_votes_new_poll_votes_unread)
        } else {
            null
        }
}
