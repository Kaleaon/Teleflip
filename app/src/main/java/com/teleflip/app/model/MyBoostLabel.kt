package com.teleflip.app.model

/**
 * Display label for boosts given by the
 * current user (slice 359).
 * TdApi.SupergroupFullInfo.myBoostCount
 * was dropped everywhere: the FullInfo
 * update only extracted paid-message
 * stars and a few flags, so a group or
 * channel the user personally boosted --
 * their own contribution, shown in every
 * other client -- looked exactly like
 * one they never boosted, next to the
 * overall boost level. Zero (or unknown)
 * renders nothing. Display only;
 * rendering it never marks anything read
 * and never gives a boost.
 */
object MyBoostLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(myBoostCount: Int): String? = contentDescription(myBoostCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(myBoostCount: Int): String? =
        when {
            myBoostCount <= 0 -> null
            myBoostCount == 1 -> "1 boost from you"
            else -> "$myBoostCount boosts from you"
        }
}
