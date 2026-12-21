package com.teleflip.app.model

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
    fun metaSuffix(canEnablePaidMessages: Boolean): String? = if (canEnablePaidMessages) " \u00b7 can enable paid messages" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(canEnablePaidMessages: Boolean): String? = if (canEnablePaidMessages) "you can enable paid messages" else null
}
