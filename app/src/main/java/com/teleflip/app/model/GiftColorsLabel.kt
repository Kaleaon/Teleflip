package com.teleflip.app.model

/**
 * Display label for upgraded gift colors.
 * TDLib carries them on `TdApi.Chat`
 * (`upgradedGiftColors`, null when none) and
 * keeps them live with
 * `UpdateChatAccentColors`; both were dropped,
 * so nothing in the list said the chat wears
 * gift colors. The model stores only whether
 * they are set. Display only.
 */
object GiftColorsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasGiftColors: Boolean): String? = if (hasGiftColors) " · gift colors" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasGiftColors: Boolean): String? = if (hasGiftColors) "has gift colors" else null
}
