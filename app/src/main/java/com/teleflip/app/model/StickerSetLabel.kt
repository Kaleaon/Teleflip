package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup whose
 * sticker set the user can set (373).
 * TdApi.SupergroupFullInfo.canSetStickerSet
 * was dropped everywhere: the FullInfo
 * update only extracted counts and a few
 * flags, so a group whose sticker set the
 * user can set looked exactly like one
 * they cannot, and a flip-phone user had
 * no cue the option exists. Positive-only
 * -- cannot set or unknown renders
 * nothing, so no chat is falsely marked
 * settable. Display only; rendering it
 * never marks anything read or changes
 * the sticker set.
 */
object StickerSetLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canSetStickerSet: Boolean): UiText? = if (canSetStickerSet) UiText.resource(R.string.label_sticker_set_can_set_sticker_set) else null

    /** Spoken form for accessibility, or null when cannot set. */
    fun contentDescription(canSetStickerSet: Boolean): UiText? =
        if (canSetStickerSet) {
            UiText.resource(R.string.label_sticker_set_you_can_set_the_group)
        } else {
            null
        }
}
