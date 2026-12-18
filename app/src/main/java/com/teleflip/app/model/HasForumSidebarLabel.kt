package com.teleflip.app.model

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
    fun metaSuffix(hasForumSidebar: Boolean): String? = if (hasForumSidebar) " \u00b7 forum sidebar" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasForumSidebar: Boolean): String? = if (hasForumSidebar) "forum sidebar shown" else null
}
