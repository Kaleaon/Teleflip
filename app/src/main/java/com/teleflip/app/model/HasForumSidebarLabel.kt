package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a forum group that shows its
 * topic sidebar.
 * `TdApi.Supergroup.hasForumSidebar` was not
 * read anywhere, so a keypad user had no hint
 * this forum presents topics in a sidebar.
 * Display only; rendering it never marks
 * anything read.
 */
object HasForumSidebarLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasForumSidebar: Boolean): UiText? = if (hasForumSidebar) UiText.resource(R.string.label_has_forum_sidebar_forum_sidebar) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasForumSidebar: Boolean): UiText? =
        if (hasForumSidebar) {
            UiText.resource(R.string.label_has_forum_sidebar_forum_sidebar_shown)
        } else {
            null
        }
}
