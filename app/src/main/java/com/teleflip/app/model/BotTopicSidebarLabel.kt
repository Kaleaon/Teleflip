package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that has a topic
 * sidebar (slice 423).
 * TdApi.UserTypeBot.hasTopicSidebar was
 * dropped everywhere: only the threaded-bot
 * marker (UserTypeBot.hasTopics,
 * BotTopicsLabel) and the other bot markers
 * (slices 413-422) were folded in, so a bot
 * with a topic sidebar looked exactly like
 * one without. On a keypad phone there is
 * no bot profile page to glance at before
 * opening it, so the chat list/profile
 * carries the marker. Positive-only --
 * unknown, not a bot, or no topic sidebar
 * renders nothing, so no bot is falsely
 * marked. Display only; rendering it never
 * marks anything read and never opens a
 * topic or sidebar.
 */
object BotTopicSidebarLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasTopicSidebar: Boolean): UiText? = if (botHasTopicSidebar) UiText.resource(R.string.label_bot_topic_sidebar_has_topic_sidebar) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasTopicSidebar: Boolean): UiText? =
        if (botHasTopicSidebar) {
            UiText.resource(R.string.label_bot_topic_sidebar_has_topic_sidebar_2)
        } else {
            null
        }
}
