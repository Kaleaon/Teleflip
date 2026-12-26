package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup or channel
 * that only admits new members by request.
 * `TdApi.Supergroup.joinByRequest` was not
 * read anywhere, so a keypad user had no hint
 * that joining needs admin approval rather
 * than being instant. Display only; rendering
 * it never marks anything read.
 */
object JoinByRequestLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(joinByRequest: Boolean): UiText? = if (joinByRequest) UiText.resource(R.string.label_join_by_request_join_by_request) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(joinByRequest: Boolean): UiText? =
        if (joinByRequest) {
            UiText.resource(R.string.label_join_by_request_joining_needs_admin_approval)
        } else {
            null
        }
}
