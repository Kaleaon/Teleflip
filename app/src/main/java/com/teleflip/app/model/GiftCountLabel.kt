package com.teleflip.app.model

/**
 * Display label for profile gifts received
 * (slice 358). TdApi.UserFullInfo.giftCount
 * and TdApi.SupergroupFullInfo.giftCount
 * were both dropped everywhere: the FullInfo
 * updates only extracted paid-message stars
 * and a few flags, so a person, group or
 * channel whose profile carries gifts --
 * visible profile content in every other
 * client -- looked exactly like one with
 * none, and a flip-phone user had no cue
 * the gifts exist at all.
 * Zero (or unknown) renders nothing. Display
 * only; rendering it never marks anything
 * read and never sends a gift.
 */
object GiftCountLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(giftCount: Int): String? = contentDescription(giftCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(giftCount: Int): String? =
        when {
            giftCount <= 0 -> null
            giftCount == 1 -> "1 profile gift"
            else -> "$giftCount profile gifts"
        }
}
