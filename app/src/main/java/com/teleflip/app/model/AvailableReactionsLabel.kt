package com.teleflip.app.model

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
    fun metaSuffix(availableReactionsState: Int): String? =
        when (availableReactionsState) {
            1 -> " · reactions limited"
            2 -> " · no reactions"
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(availableReactionsState: Int): String? =
        when (availableReactionsState) {
            1 -> "reactions limited to a set"
            2 -> "reactions turned off"
            else -> null
        }
}
