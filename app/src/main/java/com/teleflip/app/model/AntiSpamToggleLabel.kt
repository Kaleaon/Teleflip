package com.teleflip.app.model

/**
 * Display label for a group whose
 * aggressive anti-spam the user can
 * toggle (374).
 * TdApi.SupergroupFullInfo
 * .canToggleAggressiveAntiSpam was
 * dropped everywhere (and the basic-
 * group twin until slice 471): the FullInfo
 * update only extracted counts and a few
 * flags, so a group where the user can
 * switch aggressive anti-spam on or off
 * looked exactly like one where they
 * cannot, and a flip-phone user had no
 * cue the option exists. Positive-only
 * -- cannot toggle or unknown renders
 * nothing, so no chat is falsely marked
 * toggleable. Display only; rendering
 * it never marks anything read or
 * changes the anti-spam setting.
 */
object AntiSpamToggleLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canToggleAggressiveAntiSpam: Boolean): String? = if (canToggleAggressiveAntiSpam) " · can toggle anti-spam" else null

    /** Spoken form for accessibility, or null when cannot toggle. */
    fun contentDescription(canToggleAggressiveAntiSpam: Boolean): String? = if (canToggleAggressiveAntiSpam) "you can toggle aggressive anti-spam" else null
}
