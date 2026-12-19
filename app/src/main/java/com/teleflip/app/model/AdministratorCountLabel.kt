package com.teleflip.app.model

/**
 * Display label for administrator count
 * in a supergroup (slice 364).
 * TdApi.SupergroupFullInfo
 * .administratorCount was dropped
 * everywhere: the FullInfo update only
 * extracted paid-message stars and a few
 * flags, so a group run by a team of
 * administrators looked exactly like
 * one with a single owner, and a
 * flip-phone user had no cue who to
 * appeal to or how moderated it is.
 * One or fewer (the single-owner norm,
 * or unknown) renders nothing.
 * Display only; rendering it never marks
 * anything read and never promotes or
 * demotes anyone.
 */
object AdministratorCountLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(administratorCount: Int): String? = contentDescription(administratorCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when one or fewer. */
    fun contentDescription(administratorCount: Int): String? =
        when {
            administratorCount <= 1 -> null
            else -> "$administratorCount administrators"
        }
}
