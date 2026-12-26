package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasGiftColors: Boolean): UiText? = if (hasGiftColors) UiText.resource(R.string.label_gift_colors_gift_colors) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasGiftColors: Boolean): UiText? = if (hasGiftColors) UiText.resource(R.string.label_gift_colors_has_gift_colors) else null
}
