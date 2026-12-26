package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup or
 * channel where you can enable paid
 * messages (slice 468). TdApi
 * .SupergroupFullInfo
 * .canEnablePaidMessages was only read
 * inside the group-edit settings flow;
 * the UpdateSupergroupFullInfo fold
 * never read it, so a group where paid
 * messages could be switched on looked
 * exactly like one where they could
 * not from the chat list or profile.
 * Positive-only -- cannot enable, or
 * unknown, renders nothing. Display
 * only; rendering it never marks
 * anything read and never enables
 * paid messages.
 */
object PaidMessageEnableLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canEnablePaidMessages: Boolean): UiText? =
        if (canEnablePaidMessages) {
            UiText.resource(R.string.label_paid_message_enable_can_enable_paid_messages)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(canEnablePaidMessages: Boolean): UiText? =
        if (canEnablePaidMessages) {
            UiText.resource(R.string.label_paid_message_enable_you_can_enable_paid_messages)
        } else {
            null
        }
}
