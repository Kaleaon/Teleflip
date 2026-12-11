// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Per-chat emoji themes (parity queue D2).
 *
 * Telegram lets each chat carry an emoji theme (❤️, 🌊, …) that
 * recolours the conversation on every client. TeleFlip ignored
 * TdApi.Chat.theme entirely: a theme set elsewhere showed at most
 * as a pattern background (B5), and none could be picked here.
 * This is the pure core: one option per TDLib EmojiChatTheme, the
 * picker labels, and the accent-tinted paint fallback used until
 * the theme's pattern art downloads. TDLib colours are 0xRRGGBB
 * ints with no alpha; painting needs opaque ARGB.
 */
data class ChatThemeOption(
    /** The theme's emoji name, e.g. "❤️" — also its TDLib id. */
    val name: String,
    /** Accent colour (0xRRGGBB) for light palettes, 0 if unset. */
    val lightAccent: Int = 0,
    /** Accent colour (0xRRGGBB) for dark palettes, 0 if unset. */
    val darkAccent: Int = 0,
)

object ChatThemePolicy {
    /** Most emoji themes offered in the picker menu. */
    const val MAX_OPTIONS: Int = 30

    /**
     * Stored in the per-chat theme map for a gift theme: it can be
     * shown and cleared here, but only set from a gift on another
     * client, so it never appears as a picker choice.
     */
    const val GIFT_THEME_MARKER: String = "🎁"

    /** Blank names dropped, deduped by name, capped for a keypad menu. */
    fun pickerOptions(options: List<ChatThemeOption>): List<ChatThemeOption> {
        return options.filter { it.name.isNotBlank() }.distinctBy { it.name }.take(MAX_OPTIONS)
    }

    /** Menu line, e.g. "❤️ Theme ✓" for the chat's current pick. */
    fun menuLabel(
        option: ChatThemeOption,
        currentName: String?,
    ): String = if (option.name == currentName) "${option.name} Theme ✓" else "${option.name} Theme"

    /** What the chat's current theme is called, for toasts/titles. */
    fun currentLabel(currentName: String?): String =
        when {
            currentName.isNullOrBlank() -> "No chat theme"
            currentName == GIFT_THEME_MARKER -> "🎁 Gift theme"
            else -> "$currentName Theme"
        }

    /** The accent for the active palette, falling back to the other. */
    fun accentFor(
        option: ChatThemeOption,
        forDarkTheme: Boolean,
    ): Int {
        val preferred = if (forDarkTheme) option.darkAccent else option.lightAccent
        val other = if (forDarkTheme) option.lightAccent else option.darkAccent
        return if (preferred != 0) preferred else other
    }

    /** TDLib 0xRRGGBB -> opaque ARGB for painting. */
    fun argb(rgb: Int): Int = (0xFF shl 24) or (rgb and 0xFFFFFF)

    /**
     * An ARGB colour moved [percent] of the way toward [targetRgb]
     * (0xRRGGBB) — how a saturated theme accent becomes a quiet
     * conversation background text can sit on.
     */
    fun blendToward(
        argbColor: Int,
        targetRgb: Int,
        percent: Int,
    ): Int {
        val p = percent.coerceIn(0, 100)

        fun channel(shift: Int): Int {
            val from = (argbColor shr shift) and 0xFF
            val to = (targetRgb shr shift) and 0xFF
            return from + (to - from) * p / 100
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /**
     * Background paint until the theme's pattern art is on disk:
     * the accent washed toward white on light palettes, toward
     * black on dark ones. Empty when the theme carries no accent,
     * so the palette colour stays.
     */
    fun paintFallbackColors(
        option: ChatThemeOption,
        forDarkTheme: Boolean,
    ): List<Int> {
        val accent = accentFor(option, forDarkTheme)
        if (accent == 0) return emptyList()
        val washed =
            if (forDarkTheme) {
                blendToward(argb(accent), 0x000000, 72)
            } else {
                blendToward(argb(accent), 0xFFFFFF, 85)
            }
        return listOf(washed)
    }
}
