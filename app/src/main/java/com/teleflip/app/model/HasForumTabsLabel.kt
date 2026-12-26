package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a forum supergroup that shows
 * topic tabs. `TdApi.Supergroup.hasForumTabs` was
 * not read anywhere, so a keypad user had no hint
 * this forum presents its topics as tabs.
 * Display only; rendering it never marks anything
 * read.
 */
object HasForumTabsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasForumTabs: Boolean): UiText? = if (hasForumTabs) UiText.resource(R.string.label_has_forum_tabs_forum_tabs) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasForumTabs: Boolean): UiText? =
        if (hasForumTabs) {
            UiText.resource(R.string.label_has_forum_tabs_forum_tabs_2)
        } else {
            null
        }
}
