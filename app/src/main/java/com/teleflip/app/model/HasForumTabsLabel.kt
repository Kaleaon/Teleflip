package com.teleflip.app.model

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
    fun metaSuffix(hasForumTabs: Boolean): String? = if (hasForumTabs) " \u00b7 forum tabs" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasForumTabs: Boolean): String? =
        if (hasForumTabs) {
            "forum tabs"
        } else {
            null
        }
}
