package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(canToggleAggressiveAntiSpam: Boolean): UiText? =
        if (canToggleAggressiveAntiSpam) {
            UiText.resource(R.string.label_anti_spam_toggle_can_toggle_anti_spam)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when cannot toggle. */
    fun contentDescription(canToggleAggressiveAntiSpam: Boolean): UiText? =
        if (canToggleAggressiveAntiSpam) {
            UiText.resource(R.string.label_anti_spam_toggle_you_can_toggle_aggressive_anti)
        } else {
            null
        }
}
