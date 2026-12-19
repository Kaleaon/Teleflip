package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who keeps calls private
 * (slice 388). TdApi.UserFullInfo
 * .hasPrivateCalls was dropped
 * everywhere: the FullInfo update
 * only extracted a few flags, so a
 * partner whose calls are private
 * looked exactly like one whose
 * are not. Positive-only -- not
 * private or unknown renders
 * nothing, so no chat is falsely
 * marked. Display only; rendering
 * it never marks anything read or
 * changes the privacy setting.
 */
object PrivateCallsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(privateCalls: Boolean): String? = if (privateCalls) " · private calls" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(privateCalls: Boolean): String? = if (privateCalls) "their calls are private" else null
}
