package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup where
 * the user can enable paid reactions
 * (378). TdApi.SupergroupFullInfo
 * .canEnablePaidReaction was dropped
 * everywhere: the FullInfo update only
 * extracted counts and a few flags, so
 * a group or channel where the user
 * can enable paid reactions looked
 * exactly like one where they cannot,
 * and a flip-phone user had no cue the
 * option exists. Positive-only -- no
 * access or unknown renders nothing,
 * so no chat is falsely marked.
 * Display only; rendering it never
 * marks anything read or enables paid
 * reactions.
 */
object PaidReactionEnableLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canEnablePaidReaction: Boolean): UiText? =
        if (canEnablePaidReaction) {
            UiText.resource(R.string.label_paid_reaction_enable_can_enable_paid_reactions)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when no access. */
    fun contentDescription(canEnablePaidReaction: Boolean): UiText? =
        if (canEnablePaidReaction) {
            UiText.resource(R.string.label_paid_reaction_enable_you_can_enable_paid_reactions)
        } else {
            null
        }
}
