package com.teleflip.app.model

/**
 * Display label for a supergroup whose
 * location the user can set (slice 372).
 * TdApi.SupergroupFullInfo.canSetLocation
 * was dropped everywhere: the FullInfo
 * update only extracted counts and a few
 * flags, so a location group the user can
 * reposition looked exactly like one they
 * cannot, and a flip-phone user had no cue
 * the option exists. Positive-only --
 * cannot set or unknown renders nothing,
 * so no chat is falsely marked settable.
 * Display only; rendering it never marks
 * anything read or changes the location.
 */
object SetLocationLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canSetLocation: Boolean): String? = if (canSetLocation) " · can set location" else null

    /** Spoken form for accessibility, or null when cannot set. */
    fun contentDescription(canSetLocation: Boolean): String? = if (canSetLocation) "you can set the group location" else null
}
