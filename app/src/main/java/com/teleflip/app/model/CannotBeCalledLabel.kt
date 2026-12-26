package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat
 * partner who cannot be called
 * (slice 390). TdApi.UserFullInfo
 * .canBeCalled was dropped
 * everywhere: the FullInfo update
 * only extracted a few flags, so a
 * partner whose privacy settings
 * block calls looked exactly like
 * one who can be called. Stored
 * inverted as cannotBeCalled, so
 * callable or unknown renders
 * nothing and no chat is falsely
 * marked; bot chats are suppressed
 * by the caller. Display only;
 * rendering it never marks
 * anything read or places a call.
 */
object CannotBeCalledLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(cannotBeCalled: Boolean): UiText? = if (cannotBeCalled) UiText.resource(R.string.label_cannot_be_called_cannot_be_called) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(cannotBeCalled: Boolean): UiText? =
        if (cannotBeCalled) {
            UiText.resource(R.string.label_cannot_be_called_they_cannot_be_called)
        } else {
            null
        }
}
