package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup or
 * channel that has its own group
 * sticker set (slice 470). TdApi
 * .SupergroupFullInfo.stickerSetId
 * was never read by the
 * UpdateSupergroupFullInfo fold --
 * only canSetStickerSet (whether the
 * user may set one) and
 * customEmojiStickerSetId were -- so
 * a group with a sticker set already
 * chosen looked exactly like one
 * with none from the chat list or
 * profile. Positive-only -- no set,
 * or unknown, renders nothing; the
 * raw set id is never stored or
 * shown. Display only; rendering it
 * never marks anything read and
 * never opens or changes the set.
 */
object GroupStickerSetLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasGroupStickerSet: Boolean): UiText? = if (hasGroupStickerSet) UiText.resource(R.string.label_group_sticker_set_group_sticker_set) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(hasGroupStickerSet: Boolean): UiText? =
        if (hasGroupStickerSet) {
            UiText.resource(R.string.label_group_sticker_set_has_a_group_sticker_set)
        } else {
            null
        }
}
