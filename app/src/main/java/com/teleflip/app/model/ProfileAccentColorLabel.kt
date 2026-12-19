package com.teleflip.app.model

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
    fun metaSuffix(hasProfileAccentColor: Boolean): String? = if (hasProfileAccentColor) " · profile accent color" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasProfileAccentColor: Boolean): String? = if (hasProfileAccentColor) "has profile accent color" else null
}
