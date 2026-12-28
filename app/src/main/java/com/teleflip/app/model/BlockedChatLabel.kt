package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a blocked chat. TDLib carries the
 * state on `TdApi.Chat` (`blockList`: null when not
 * blocked, `BlockListMain` when blocked,
 * `BlockListStories` when only stories are blocked)
 * and keeps it live with `UpdateChatBlockList`; it was
 * dropped everywhere, so nothing in the list said the
 * chat is blocked. The model stores the [NONE]/[MAIN]/
 * [STORIES] code. Display only.
 */
object BlockedChatLabel {
    const val NONE = 0
    const val MAIN = 1
    const val STORIES = 2

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(state: Int): UiText? =
        when (state) {
            MAIN -> UiText.resource(R.string.label_blocked_chat_blocked)
            STORIES -> UiText.resource(R.string.label_blocked_chat_stories_blocked)
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(state: Int): UiText? =
        when (state) {
            MAIN -> UiText.resource(R.string.label_blocked_chat_blocked_2)
            STORIES -> UiText.resource(R.string.label_blocked_chat_stories_blocked_2)
            else -> null
        }
}
