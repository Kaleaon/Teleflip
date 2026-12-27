package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat's available reactions.
 * `TdApi.Chat.availableReactions` and
 * `UpdateChatAvailableReactions` were both
 * dropped, so nothing in the list warned that a
 * chat limits reactions to a fixed set — or
 * turns them off entirely — before a keypad user
 * opened it and tried to react. The model stores
 * only the kind as a code (see
 * ChatModel.availableReactionsState). Display
 * only; the reaction set itself is not edited
 * here.
 */
object AvailableReactionsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(availableReactionsState: Int): UiText? =
        when (availableReactionsState) {
            1 -> UiText.resource(R.string.label_available_reactions_reactions_limited)
            2 -> UiText.resource(R.string.label_available_reactions_no_reactions)
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(availableReactionsState: Int): UiText? =
        when (availableReactionsState) {
            1 -> UiText.resource(R.string.label_available_reactions_reactions_limited_to_a_set)
            2 -> UiText.resource(R.string.label_available_reactions_reactions_turned_off)
            else -> null
        }
}
