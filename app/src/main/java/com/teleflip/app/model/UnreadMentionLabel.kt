package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for an unread mention of the signed-in user.
 * TDLib carries it in `Message.containsUnreadMention`; it was
 * dropped everywhere, so a group message that @-mentioned the
 * user looked like any other unread message while scrolling
 * with the D-pad. Display only: rendering this label never
 * marks anything read — that still happens only when the
 * chat is actually opened.
 */
object UnreadMentionLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · @ mention" — or null when there is no unread
     * mention of the user in this message.
     */
    fun metaSuffix(containsUnreadMention: Boolean): UiText? = if (containsUnreadMention) UiText.resource(R.string.label_unread_mention_mention) else null

    /** Spoken form for accessibility, or null if no mention. */
    fun contentDescription(containsUnreadMention: Boolean): UiText? =
        if (containsUnreadMention) {
            UiText.resource(R.string.label_unread_mention_mentions_you_unread)
        } else {
            null
        }
}
