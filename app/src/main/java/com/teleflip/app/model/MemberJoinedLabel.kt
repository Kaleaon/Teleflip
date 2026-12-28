// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Joined-date label for a group member
 * (slice 532). TdApi.ChatMember
 * .joinedChatDate was dropped in every
 * member-list mapping: rows folded in
 * name, role and online status, but
 * never when the member joined, so a
 * founding member looked exactly like
 * someone who arrived yesterday.
 * Positive-only -- 0 (unknown) renders
 * nothing. Shown in the member actions
 * menu title. Display only; rendering
 * it never fetches or opens anything.
 * Pure, plain-JUnit testable.
 */
object MemberJoinedLabel {
    /** "joined yyyy-MM-dd", or null when unknown. */
    fun joinedLabel(joinedChatDate: Int): UiText? {
        if (joinedChatDate <= 0) return null
        val date =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(joinedChatDate * 1000L))
        return UiText.resource(R.string.label_member_joined_joined, date)
    }

    /** Menu-title suffix, or null when unknown. */
    fun titleSuffix(joinedChatDate: Int): UiText? = joinedLabel(joinedChatDate)?.let { UiText.resource(R.string.label_member_joined_value, it) }
}
