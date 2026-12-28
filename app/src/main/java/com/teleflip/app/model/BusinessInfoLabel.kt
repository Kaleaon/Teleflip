package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat
 * partner who has business info
 * (slice 396).
 * TdApi.UserFullInfo
 * .businessInfo was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a business partner looked
 * exactly like an ordinary user.
 * Stored positive-only as
 * hasBusinessInfo, so unknown or
 * no business info renders
 * nothing and nobody is falsely
 * marked; the location and hours
 * are never stored or shown.
 * Slice 509 packs this flag, the
 * start-page flag (473) and the
 * start-page sticker presence into
 * one mask, freeing a ChatModel
 * constructor slot at the JVM
 * 255-slot limit. Display only;
 * rendering it never marks
 * anything read.
 */
object BusinessInfoLabel {
    /**
     * Packed mask (slice 509): 0 =
     * unknown / no business info,
     * 1 = business info, 3 = plus a
     * start page, 7 = plus a sticker
     * on that page. A start page
     * without business info, or a
     * sticker without a page, cannot
     * occur and is dropped.
     */
    fun stateOf(
        hasBusinessInfo: Boolean,
        hasBusinessStartPage: Boolean,
        hasStartPageSticker: Boolean,
    ): Int =
        when {
            !hasBusinessInfo -> 0
            !hasBusinessStartPage -> 1
            hasStartPageSticker -> 7
            else -> 3
        }

    /** Slice 396 presence, derived from the packed mask. */
    fun hasInfoOf(state: Int): Boolean = state and 1 != 0

    /** Slice 473 presence, derived from the packed mask. */
    fun hasStartPageOf(state: Int): Boolean = state and 2 != 0

    /** Slice 509 sticker presence, derived from the packed mask. */
    fun hasStartPageStickerOf(state: Int): Boolean = state and 4 != 0

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessInfo: Boolean): UiText? = if (hasBusinessInfo) UiText.resource(R.string.label_business_info_business_info) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessInfo: Boolean): UiText? = if (hasBusinessInfo) UiText.resource(R.string.label_business_info_business_info_2) else null
}
