package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a forum chat that opens as a topic list.
 * TDLib carries the flag on `TdApi.Chat` (`viewAsTopics`) and
 * keeps it live with `UpdateChatViewAsTopics`; it was dropped
 * everywhere, so a topics chat looked like any other chat in
 * the list until it opened differently. Display only.
 */
object ViewAsTopicsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(viewAsTopics: Boolean): UiText? = if (viewAsTopics) UiText.resource(R.string.label_view_as_topics_topics) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(viewAsTopics: Boolean): UiText? = if (viewAsTopics) UiText.resource(R.string.label_view_as_topics_viewed_as_topics) else null
}
