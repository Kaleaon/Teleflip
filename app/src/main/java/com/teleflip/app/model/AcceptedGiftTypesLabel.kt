package com.teleflip.app.model

/**
 * Display label for the gift types
 * a direct-chat partner accepts
 * (slice 478). TDLib carries them
 * on `TdApi.UserFullInfo`
 * `.giftSettings.acceptedGiftTypes`
 * (unlimited, limited, upgraded,
 * channel, and premium-subscription
 * gifts); only showGiftButton
 * (slice 399) was folded, so which
 * gifts a partner accepts was
 * dropped. Stored positive-only as
 * a bitmask (1/2/4/8/16 in that
 * order), so 0 is unknown or none
 * accepted and renders nothing.
 * Display only; rendering it never
 * marks anything read, fetches, or
 * opens anything.
 */
object AcceptedGiftTypesLabel {
    /** Pack the five accepted flags into the stored bitmask. */
    fun maskOf(
        unlimited: Boolean,
        limited: Boolean,
        upgraded: Boolean,
        fromChannels: Boolean,
        premiumSubscription: Boolean,
    ): Int =
        (if (unlimited) 1 else 0) or (if (limited) 2 else 0) or (if (upgraded) 4 else 0) or
            (if (fromChannels) 8 else 0) or (if (premiumSubscription) 16 else 0)

    private fun names(mask: Int): List<String> =
        listOfNotNull(
            if (mask and 1 != 0) "unlimited" else null,
            if (mask and 2 != 0) "limited" else null,
            if (mask and 4 != 0) "upgraded" else null,
            if (mask and 8 != 0) "channel" else null,
            if (mask and 16 != 0) "premium subscription" else null,
        )

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(mask: Int): String? = names(mask).takeIf { it.isNotEmpty() }?.joinToString(", ", " · accepts gifts: ")

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(mask: Int): String? = names(mask).takeIf { it.isNotEmpty() }?.joinToString(", ", "accepts gifts: ")
}
