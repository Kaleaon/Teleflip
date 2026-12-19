package com.teleflip.app.model

/**
 * Display label for boosts still needed
 * to unrestrict a restricted supergroup
 * (slice 361).
 * TdApi.SupergroupFullInfo
 * .unrestrictBoostCount was dropped
 * everywhere: the FullInfo update only
 * extracted paid-message stars and a few
 * flags, so a restricted group or channel
 * that a known number of boosts would
 * unrestrict looked exactly like one with
 * no such path, and a flip-phone user had
 * no cue the restriction could be lifted
 * at all. Zero (or unknown) renders
 * nothing. Display only; rendering it
 * never marks anything read and never
 * gives a boost.
 */
object UnrestrictBoostLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(unrestrictBoostCount: Int): String? = contentDescription(unrestrictBoostCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(unrestrictBoostCount: Int): String? =
        when {
            unrestrictBoostCount <= 0 -> null
            unrestrictBoostCount == 1 -> "1 boost to unrestrict"
            else -> "$unrestrictBoostCount boosts to unrestrict"
        }
}
