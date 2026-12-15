package com.teleflip.app.browser

import kotlin.math.roundToInt

/**
 * Scroll-bar size choice for the in-app browser,
 * kept pure so the cycling, sanitizing, wording,
 * and dp-to-px rules are unit-testable without a
 * WebView.
 *
 * The value selects how thick the WebView's
 * scroll bars draw
 * ([android.view.View.setScrollBarSize]). Unlike
 * the fade delay/duration, the platform default
 * size is a themed dimension rather than one
 * number, so [DEFAULT_SIZE_DP] is a sentinel
 * meaning "the size this WebView shipped with":
 * the controller captures that pixel size before
 * applying anything and restores it exactly, so
 * existing installs see no change and cycling
 * back to Default is a true restore, never an
 * approximation. The wider steps make the thumb
 * easier to spot on a narrow, low-resolution
 * flip-phone screen, where the shipped hairline
 * is easy to lose while D-pad scrolling — the
 * reader's choice rather than a new default. A
 * mini-app session always keeps the default
 * whatever the stored choice says, so a mini app
 * keeps the exact appearance it shipped with.
 * Unknown stored values sanitize to the default.
 */
object BrowserScrollBarSize {
    const val DEFAULT_SIZE_DP = 0

    val SIZES_DP = listOf(DEFAULT_SIZE_DP, 8, 12, 16)

    /** The next size in the menu cycle, wrapping at the end. */
    fun next(currentDp: Int): Int {
        val index = SIZES_DP.indexOf(sanitize(currentDp))
        return SIZES_DP[(index + 1) % SIZES_DP.size]
    }

    /**
     * A known size; [DEFAULT_SIZE_DP] for anything
     * else, so a stale or hand-edited prefs value
     * can never hand the WebView a bogus size.
     */
    fun sanitize(sizeDp: Int): Int = if (sizeDp in SIZES_DP) sizeDp else DEFAULT_SIZE_DP

    /** The size this session actually renders with. */
    fun effective(
        storedDp: Int,
        allowSizeChoice: Boolean,
    ): Int = if (allowSizeChoice) sanitize(storedDp) else DEFAULT_SIZE_DP

    /**
     * Pixel size to hand the WebView: the captured
     * shipped size for [DEFAULT_SIZE_DP], otherwise
     * the chosen dp at this display's density,
     * never below one pixel.
     */
    fun sizePx(
        sizeDp: Int,
        density: Float,
        defaultPx: Int,
    ): Int =
        when (val sanitized = sanitize(sizeDp)) {
            DEFAULT_SIZE_DP -> defaultPx
            else -> (sanitized * density).roundToInt().coerceAtLeast(1)
        }

    /** Human-readable name for a size, for menu and announcements. */
    fun displayName(sizeDp: Int): String =
        when (sanitize(sizeDp)) {
            8 -> "Wide"
            12 -> "Wider"
            16 -> "Widest"
            else -> "Default"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(sizeDp: Int): String = "📜 Scroll bar size: ${displayName(sizeDp)}"

    /** Plain-language announcement after a change. */
    fun announcement(sizeDp: Int): String = "Scroll bar size ${displayName(sizeDp)}"
}
