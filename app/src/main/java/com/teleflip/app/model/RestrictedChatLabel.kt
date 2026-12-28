package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat Telegram has restricted.
 * `TdApi.Supergroup.restrictionInfo` was not read
 * anywhere at chat level, so a keypad user got no
 * warning before opening a chat Telegram restricts
 * or marks as sensitive content; the direct-chat
 * half, `TdApi.User.restrictionInfo`, was likewise
 * dropped until slice 345 folded it into the same
 * chat field. The model stores a code (0 none,
 * 1 restricted, 2 sensitive content; sensitive
 * wins if both are set, as the more specific
 * warning); other codes render nothing. Display
 * only; rendering it never marks anything read.
 */
object RestrictedChatLabel {
    /** Model code for a restriction marking. */
    fun stateOf(
        hasRestriction: Boolean,
        hasSensitiveContent: Boolean,
    ): Int =
        when {
            hasSensitiveContent -> 2
            hasRestriction -> 1
            else -> 0
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(restrictionState: Int): UiText? =
        when (restrictionState) {
            1 -> UiText.resource(R.string.label_restricted_chat_restricted)
            2 -> UiText.resource(R.string.label_restricted_chat_sensitive_content)
            else -> null
        }

    /** Spoken form for accessibility, or null when unmarked. */
    fun contentDescription(restrictionState: Int): UiText? =
        when (restrictionState) {
            1 -> UiText.resource(R.string.label_restricted_chat_warning_telegram_restricted_this_cha)
            2 -> UiText.resource(R.string.label_restricted_chat_warning_this_chat_has_sensitive)
            else -> null
        }
}
