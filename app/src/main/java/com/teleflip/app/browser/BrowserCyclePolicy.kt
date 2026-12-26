package com.teleflip.app.browser

import kotlin.math.roundToInt

/**
 * Single selectable value in a [BrowserCyclePolicy], carrying its
 * human-readable [displayName] and an optional custom [announcement]
 * when the setting's spoken feedback adds explanatory context beyond
 * the default `"<prefix> <displayName>"` wording.
 */
data class BrowserCycleOption<T : Any>(
    val value: T,
    val displayName: String,
    val announcement: String? = null,
)

/**
 * Pure policy for a cyclic multi-option browser setting, kept free of
 * Android and WebView dependencies so cycling, sanitization, mini-app
 * fallback, and wording rules are unit-testable directly.
 *
 * Unknown or missing stored values sanitize to [defaultValue], and
 * mini-app sessions (`allowChoice = false`) always receive [defaultValue].
 */
class BrowserCyclePolicy<T : Any>(
    val defaultValue: T,
    options: List<BrowserCycleOption<T>>,
    private val menuPrefix: String,
    private val announcementPrefix: String,
    private val normalize: (T) -> T = { it },
) {
    val values: List<T> = options.map { it.value }
    private val optionsByValue: Map<T, BrowserCycleOption<T>> = options.associateBy { it.value }

    init {
        require(defaultValue in optionsByValue) { "defaultValue must be present in options" }
    }

    /** A known value, normalized; [defaultValue] for anything else. */
    fun sanitize(value: T?): T {
        val normalized = value?.let(normalize)
        return if (normalized != null && normalized in optionsByValue) normalized else defaultValue
    }

    /** The next value in the menu cycle, wrapping at the end. */
    fun next(current: T?): T {
        val index = values.indexOf(sanitize(current))
        return values[(index + 1) % values.size]
    }

    /** The value this session actually applies. */
    fun effective(
        stored: T?,
        allowChoice: Boolean,
    ): T = if (allowChoice) sanitize(stored) else defaultValue

    /** Human-readable name for a value, for menu and announcements. */
    fun displayName(value: T?): String = optionsByValue.getValue(sanitize(value)).displayName

    /** Menu label carrying the current choice. */
    fun menuLabel(value: T?): String = "$menuPrefix: ${displayName(value)}"

    /** Plain-language announcement after a change. */
    fun announcement(value: T?): String {
        val option = optionsByValue.getValue(sanitize(value))
        return option.announcement ?: "$announcementPrefix ${option.displayName}"
    }
}

/**
 * Consolidated policies and pure helpers for the in-app browser's
 * cyclic multi-option settings.
 */
object BrowserCyclePolicies {
    const val CACHE_DEFAULT_MODE = -1
    const val CACHE_PREFER_SAVED_MODE = 1
    const val CACHE_ALWAYS_FRESH_MODE = 2

    /** Opaque white: the shipped platform background (0xFFFFFFFF). */
    const val PAGE_BACKGROUND_WHITE = -1

    /** Opaque black: no white flash at night (0xFF000000). */
    const val PAGE_BACKGROUND_BLACK = -16777216

    /** Opaque dark grey: softer than black behind pages (0xFF212121). */
    const val PAGE_BACKGROUND_DARK_GREY = -14606047

    const val SCROLL_BAR_DEFAULT_SIZE_DP = 0

    private val trimLowercase: (String) -> String = { it.trim().lowercase() }

    val CACHE_MODE: BrowserCyclePolicy<Int> =
        BrowserCyclePolicy(
            defaultValue = CACHE_DEFAULT_MODE,
            options =
                listOf(
                    BrowserCycleOption(CACHE_DEFAULT_MODE, "Default"),
                    BrowserCycleOption(CACHE_PREFER_SAVED_MODE, "Prefer saved pages"),
                    BrowserCycleOption(CACHE_ALWAYS_FRESH_MODE, "Always fresh"),
                ),
            menuPrefix = "🗄 Cache",
            announcementPrefix = "Cache",
        )

    val LAYOUT_ALGORITHM: BrowserCyclePolicy<String> =
        BrowserCyclePolicy(
            defaultValue = "text-autosizing",
            options =
                listOf(
                    BrowserCycleOption(
                        value = "text-autosizing",
                        displayName = "Text autosizing",
                        announcement = "Page layout Text autosizing — text sized for the screen",
                    ),
                    BrowserCycleOption(
                        value = "single-column",
                        displayName = "Single column",
                        announcement = "Page layout Single column — pages reflow to the screen width",
                    ),
                    BrowserCycleOption(
                        value = "normal",
                        displayName = "Normal",
                        announcement = "Page layout Normal — pages lay out as written",
                    ),
                ),
            menuPrefix = "📰 Page layout",
            announcementPrefix = "Page layout",
            normalize = trimLowercase,
        )

    val PAGE_BACKGROUND: BrowserCyclePolicy<Int> =
        BrowserCyclePolicy(
            defaultValue = PAGE_BACKGROUND_WHITE,
            options =
                listOf(
                    BrowserCycleOption(PAGE_BACKGROUND_WHITE, "White"),
                    BrowserCycleOption(PAGE_BACKGROUND_BLACK, "Black"),
                    BrowserCycleOption(PAGE_BACKGROUND_DARK_GREY, "Dark grey"),
                ),
            menuPrefix = "🎨 Page background",
            announcementPrefix = "Page background",
        )

    val SCROLL_BAR_STYLE: BrowserCyclePolicy<String> =
        BrowserCyclePolicy(
            defaultValue = "inside-overlay",
            options =
                listOf(
                    BrowserCycleOption("inside-overlay", "Inside, over page"),
                    BrowserCycleOption("inside-inset", "Inside, beside text"),
                    BrowserCycleOption("outside-overlay", "Outside, over page"),
                    BrowserCycleOption("outside-inset", "Outside, beside text"),
                ),
            menuPrefix = "📜 Scroll bar style",
            announcementPrefix = "Scroll bar style",
            normalize = trimLowercase,
        )

    val SCROLL_BAR_SIDE: BrowserCyclePolicy<String> =
        BrowserCyclePolicy(
            defaultValue = "right",
            options =
                listOf(
                    BrowserCycleOption("right", "Right"),
                    BrowserCycleOption("left", "Left"),
                ),
            menuPrefix = "📜 Scroll bar side",
            announcementPrefix = "Scroll bar side",
            normalize = trimLowercase,
        )

    val SCROLL_BAR_FADE_DELAY: BrowserCyclePolicy<Int> =
        BrowserCyclePolicy(
            defaultValue = 300,
            options =
                listOf(
                    BrowserCycleOption(300, "Default"),
                    BrowserCycleOption(1000, "1 second"),
                    BrowserCycleOption(2500, "2.5 seconds"),
                    BrowserCycleOption(5000, "5 seconds"),
                ),
            menuPrefix = "📜 Scroll bar fade delay",
            announcementPrefix = "Scroll bar fade delay",
        )

    val SCROLL_BAR_FADE_DURATION: BrowserCyclePolicy<Int> =
        BrowserCyclePolicy(
            defaultValue = 250,
            options =
                listOf(
                    BrowserCycleOption(250, "Default"),
                    BrowserCycleOption(500, "0.5 seconds"),
                    BrowserCycleOption(1000, "1 second"),
                    BrowserCycleOption(2000, "2 seconds"),
                ),
            menuPrefix = "📜 Scroll bar fade duration",
            announcementPrefix = "Scroll bar fade duration",
        )

    val SCROLL_BAR_SIZE: BrowserCyclePolicy<Int> =
        BrowserCyclePolicy(
            defaultValue = SCROLL_BAR_DEFAULT_SIZE_DP,
            options =
                listOf(
                    BrowserCycleOption(SCROLL_BAR_DEFAULT_SIZE_DP, "Default"),
                    BrowserCycleOption(8, "Wide"),
                    BrowserCycleOption(12, "Wider"),
                    BrowserCycleOption(16, "Widest"),
                ),
            menuPrefix = "📜 Scroll bar size",
            announcementPrefix = "Scroll bar size",
        )

    val TEXT_ENCODING: BrowserCyclePolicy<BrowserTextEncoding> =
        BrowserCyclePolicy(
            defaultValue = BrowserTextEncoding.DEFAULT,
            options =
                BrowserTextEncoding.entries.map { choice ->
                    BrowserCycleOption(
                        value = choice,
                        displayName = choice.label,
                        announcement = BrowserTextEncoding.announcement(choice),
                    )
                },
            menuPrefix = "🔤 Text encoding",
            announcementPrefix = "Text encoding",
        )

    /**
     * Plain-language cache-mode announcement after a change. While
     * private mode is on the new choice is only stored, not applied,
     * so the announcement notes that it takes effect once private
     * mode is turned off.
     */
    fun cacheModeAnnouncement(
        mode: Int,
        privateModeOn: Boolean,
    ): String =
        if (privateModeOn) {
            "Cache ${CACHE_MODE.displayName(mode)} when private is off"
        } else {
            CACHE_MODE.announcement(mode)
        }

    /**
     * Pixel size to hand the WebView for scroll-bar thickness: the
     * captured shipped size for [SCROLL_BAR_DEFAULT_SIZE_DP],
     * otherwise the chosen dp at this display's density, never
     * below one pixel.
     */
    fun scrollBarSizePx(
        sizeDp: Int,
        density: Float,
        defaultPx: Int,
    ): Int =
        when (val sanitized = SCROLL_BAR_SIZE.sanitize(sizeDp)) {
            SCROLL_BAR_DEFAULT_SIZE_DP -> defaultPx
            else -> (sanitized * density).roundToInt().coerceAtLeast(1)
        }
}
