package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat hidden inside
 * its community (slice 484).
 * TdApi.CommunityChat.isHidden was
 * dropped everywhere:
 * UpdateCommunityFullInfo was never
 * dispatched, so a chat its community
 * keeps hidden looked exactly like a
 * listed one. Positive-only -- not
 * hidden or unknown renders nothing, so
 * no chat is falsely marked hidden.
 * Display only; rendering it never
 * marks anything read or changes the
 * community listing.
 */
object HiddenInCommunityLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isHiddenInCommunity: Boolean): UiText? =
        if (isHiddenInCommunity) {
            UiText.resource(R.string.label_hidden_in_community_hidden_in_community)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(isHiddenInCommunity: Boolean): UiText? =
        if (isHiddenInCommunity) {
            UiText.resource(R.string.label_hidden_in_community_hidden_in_community_2)
        } else {
            null
        }
}
