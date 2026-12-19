// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/*
 * Font-size setting (parity queue B6, Dec 10 2026). Every text size
 * in the app is a hardcoded sp literal in a layout or a programmatic
 * textSize, so the one lever that scales all of it at once is
 * Configuration.fontScale: the Settings cycle stores an option id,
 * FontSizeApplier wraps each activity's base context with
 * fontScale = system fontScale × option scale, and every sp in the
 * app follows. Multiplying (not replacing) keeps a system-wide
 * large-text accessibility choice in force underneath TeleFlip's
 * own setting. Pure: no Android classes, plain-JUnit testable.
 */
object FontSizePolicy {
    /** One selectable size: stable stored id, label, sp multiplier. */
    data class Option(
        val id: String,
        val displayName: String,
        val scale: Float,
    )

    /** SharedPreferences key the Settings cycle stores the choice under. */
    const val PREF_KEY: String = "pref_font_size"

    val SMALL: Option = Option("small", "Small", 0.85f)
    val NORMAL: Option = Option("normal", "Normal", 1.0f)
    val LARGE: Option = Option("large", "Large", 1.15f)
    val EXTRA_LARGE: Option = Option("extra_large", "Extra Large", 1.3f)

    /** Cycle order in Settings, smallest first. */
    val OPTIONS: List<Option> = listOf(SMALL, NORMAL, LARGE, EXTRA_LARGE)

    /** Today's rendering: picking Normal changes nothing on screen. */
    val DEFAULT: Option = NORMAL

    /*
     * Bounds for the effective scale. The floor keeps the smallest
     * metadata (12sp) from shrinking past legibility when a small
     * system scale meets Small; the 2.0x ceiling satisfies WCAG 2.2
     * SC 1.4.4 Resize Text (Level AA) at 200% scale now that text
     * controls and containers expand via wrap_content and minHeight.
     */
    const val MIN_EFFECTIVE_SCALE: Float = 0.8f
    const val MAX_EFFECTIVE_SCALE: Float = 2.0f

    /** The option for a stored id; unknown/null falls back to Normal. */
    fun byId(id: String?): Option = OPTIONS.firstOrNull { it.id == id } ?: DEFAULT

    /** The next option in the Settings cycle, wrapping at the end. */
    fun next(id: String?): Option {
        val index = OPTIONS.indexOf(byId(id))
        return OPTIONS[(index + 1) % OPTIONS.size]
    }

    /** Settings button label, e.g. "Large (115%)". */
    fun labelFor(id: String?): String {
        val option = byId(id)
        return "${option.displayName} (${(option.scale * 100).toInt()}%)"
    }

    /**
     * The fontScale to apply: the system scale multiplied by the
     * chosen option, clamped to the legible range. A non-positive
     * or NaN system scale (should not happen; Configuration defaults
     * to 1.0) is treated as 1.0 so the UI can never collapse.
     */
    fun effectiveScale(
        systemScale: Float,
        id: String?,
    ): Float {
        val system = if (systemScale.isNaN() || systemScale <= 0f) 1.0f else systemScale
        return (system * byId(id).scale).coerceIn(MIN_EFFECTIVE_SCALE, MAX_EFFECTIVE_SCALE)
    }
}
