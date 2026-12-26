package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup or
 * channel whose chat history is
 * visible to new members (slice 469).
 * TdApi.SupergroupFullInfo
 * .isAllHistoryAvailable was only
 * read inside the group-settings
 * flow; the UpdateSupergroupFullInfo
 * fold never read it, so a group
 * whose history new members can see
 * looked exactly like one where they
 * cannot from the chat list or
 * profile. Positive-only -- hidden,
 * or unknown, renders nothing.
 * Display only; rendering it never
 * marks anything read and never
 * changes the history setting.
 */
object HistoryVisibilityLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(historyVisibleToNewMembers: Boolean): UiText? =
        if (historyVisibleToNewMembers) {
            UiText.resource(R.string.label_history_visibility_history_visible_to_new_members)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(historyVisibleToNewMembers: Boolean): UiText? =
        if (historyVisibleToNewMembers) {
            UiText.resource(R.string.label_history_visibility_history_visible_to_new_members_2)
        } else {
            null
        }
}
