package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a forum group where the
 * signed-in user may not create new topics.
 * `Chat.permissions.canCreateTopics` was not
 * read anywhere in the chat list, so nothing
 * warned a keypad user before they opened a
 * forum group and found no way to start a
 * topic. The model stores the raw flag (forum
 * groups only, and only when basic messages
 * are allowed, so it never piles onto the
 * read-only marker and never shows on a
 * non-forum group where topics do not exist);
 * false renders nothing. Display only;
 * rendering it never marks anything read.
 */
object TopicsLockedLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isTopicsLockedGroup: Boolean): UiText? = if (isTopicsLockedGroup) UiText.resource(R.string.label_topics_locked_no_new_topics) else null

    /** Spoken form for accessibility, or null when allowed. */
    fun contentDescription(isTopicsLockedGroup: Boolean): UiText? =
        if (isTopicsLockedGroup) {
            UiText.resource(R.string.label_topics_locked_you_cannot_create_new_topics)
        } else {
            null
        }
}
