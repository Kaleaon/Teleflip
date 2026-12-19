package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who shows a gift button
 * (slice 399).
 * TdApi.UserFullInfo.giftSettings
 * .showGiftButton was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a partner who shows a gift
 * button looked exactly like one
 * who does not. Stored
 * positive-only as showsGiftButton,
 * so unknown or no gift button
 * renders nothing and nobody is
 * falsely marked.
 * Display only; rendering it
 * never marks anything read.
 */
object GiftButtonLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(showsGiftButton: Boolean): String? = if (showsGiftButton) " · gift button" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(showsGiftButton: Boolean): String? = if (showsGiftButton) "gift button" else null
}
