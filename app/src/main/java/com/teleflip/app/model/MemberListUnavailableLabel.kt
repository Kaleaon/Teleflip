package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup
 * whose member list cannot be
 * fetched (slice 391). TdApi
 * .SupergroupFullInfo.canGetMembers
 * was dropped everywhere: the
 * FullInfo update only extracted a
 * few flags, so a group whose
 * members are not fetchable looked
 * exactly like one whose are.
 * Stored inverted as
 * memberListUnavailable, so
 * fetchable or unknown renders
 * nothing and no chat is falsely
 * marked. Display only; rendering
 * it never marks anything read or
 * fetches the member list.
 */
object MemberListUnavailableLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(memberListUnavailable: Boolean): UiText? =
        if (memberListUnavailable) {
            UiText.resource(R.string.label_member_list_unavailable_member_list_unavailable)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(memberListUnavailable: Boolean): UiText? =
        if (memberListUnavailable) {
            UiText.resource(R.string.label_member_list_unavailable_member_list_unavailable_2)
        } else {
            null
        }
}
