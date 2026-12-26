package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a deliberate profile
 * accent color (slice 385). TDLib carries
 * it on `TdApi.Chat`
 * (`profileAccentColorId`, -1 when none)
 * and keeps it live with
 * `UpdateChatAccentColors`; it was
 * dropped everywhere, so a person or
 * channel who chose a profile accent
 * color looked exactly like one with the
 * default profile, and a flip-phone user
 * had no cue the customization exists.
 * The model stores only whether one is
 * set, so default profiles stay
 * unmarked. Display only; rendering it
 * never marks anything read or changes
 * the color.
 */
object ProfileAccentColorLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasProfileAccentColor: Boolean): UiText? =
        if (hasProfileAccentColor) {
            UiText.resource(R.string.label_profile_accent_color_profile_accent_color)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasProfileAccentColor: Boolean): UiText? =
        if (hasProfileAccentColor) {
            UiText.resource(R.string.label_profile_accent_color_has_profile_accent_color)
        } else {
            null
        }
}
