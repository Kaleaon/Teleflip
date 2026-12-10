// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Chat wallpaper (parity queue B5).
 *
 * TeleFlip painted every conversation with the palette colour only;
 * a wallpaper set on another client never showed, and none could be
 * picked here. This is the pure core: one option per TDLib
 * Background (installed list, or the chat's own background), its
 * fill colours, and the label/dimming rules the D-pad picker and
 * the conversation renderer share. TDLib colours are 0xRRGGBB ints
 * with no alpha; painting needs opaque ARGB.
 */
enum class WallpaperKind { WALLPAPER, FILL, PATTERN, CHAT_THEME, UNKNOWN }

data class WallpaperOption(
    val id: Long,
    val name: String,
    val isDark: Boolean,
    val kind: WallpaperKind,
    /** Fill colours as TDLib 0xRRGGBB ints; empty for a plain image. */
    val colors: List<Int> = emptyList(),
    /** Wallpaper/pattern document file id, 0 when there is none. */
    val documentFileId: Int = 0,
    /** Local path of the document once downloaded, if it already is. */
    val documentPath: String? = null,
    /** Dark-theme dimming 0..100 the chat asked for. */
    val darkThemeDimming: Int = 0,
)

object ChatWallpaperPolicy {
    /** Most installed backgrounds offered in the picker menu. */
    const val MAX_OPTIONS: Int = 30

    /** Deduped by id, first wins, capped for a keypad menu. */
    fun pickerOptions(options: List<WallpaperOption>): List<WallpaperOption> = options.distinctBy { it.id }.take(MAX_OPTIONS)

    /** Menu line, e.g. "🖼 Waves ✓" for the chat's current pick. */
    fun menuLabel(
        option: WallpaperOption,
        currentId: Long,
    ): String {
        val icon =
            when (option.kind) {
                WallpaperKind.WALLPAPER -> "🖼"
                WallpaperKind.PATTERN -> "🧩"
                WallpaperKind.FILL -> "🎨"
                WallpaperKind.CHAT_THEME -> "💬"
                WallpaperKind.UNKNOWN -> "🖼"
            }
        val name = option.name.ifBlank { "Wallpaper ${option.id}" }
        return if (option.id == currentId && currentId != 0L) "$icon $name ✓" else "$icon $name"
    }

    /** TDLib 0xRRGGBB -> opaque ARGB for painting. */
    fun argb(rgb: Int): Int = (0xFF shl 24) or (rgb and 0xFFFFFF)

    /** Dimming clamped to the 0..100 TDLib documents. */
    fun clampDimming(dimming: Int): Int = dimming.coerceIn(0, 100)

    /**
     * An ARGB colour darkened toward black by [dimming] percent —
     * how a dark theme treats a bright wallpaper so message text
     * stays readable on a small flip screen.
     */
    fun dimmed(
        argbColor: Int,
        dimming: Int,
    ): Int {
        val keep = 100 - clampDimming(dimming)
        val r = ((argbColor shr 16) and 0xFF) * keep / 100
        val g = ((argbColor shr 8) and 0xFF) * keep / 100
        val b = (argbColor and 0xFF) * keep / 100
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * The ARGB stops to paint behind the messages, top first: the
     * fill colours dimmed for a dark theme, or empty when the
     * option is an image with no fill (the image itself paints, or
     * the palette colour stays until it downloads).
     */
    fun paintColors(
        option: WallpaperOption,
        forDarkTheme: Boolean,
    ): List<Int> {
        val dimming = if (forDarkTheme) option.darkThemeDimming else 0
        return option.colors.map { dimmed(argb(it), dimming) }
    }
}
