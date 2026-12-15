package com.teleflip.app.browser

/**
 * Cache-mode choice for the in-app browser, kept
 * pure so the cycling, sanitizing, and wording
 * rules are unit-testable without a WebView.
 *
 * The stored value is the WebSettings cache-mode
 * constant itself: [DEFAULT_MODE] is
 * LOAD_DEFAULT (-1, the behaviour TeleFlip has
 * always shipped — the platform decides per page),
 * [PREFER_SAVED_MODE] is LOAD_CACHE_ELSE_NETWORK
 * (1, serve the saved copy whenever one exists,
 * even past its expiry, and only fetch what was
 * never saved — the setting that keeps pages
 * readable on a slow or flaky signal), and
 * [ALWAYS_FRESH_MODE] is LOAD_NO_CACHE (2, never
 * serve a saved copy). LOAD_CACHE_ONLY is
 * deliberately not offered: offline mode already
 * covers reading saved pages with the network
 * blocked, and two entries promising near enough
 * the same thing would only confuse the menu.
 *
 * Private mode still wins while it is on: it
 * forces LOAD_NO_CACHE whatever the stored choice
 * says, and turning it off restores the stored
 * choice rather than a hardcoded default. A
 * mini-app session always keeps the default
 * whatever the stored choice says, so a mini app
 * loads exactly as it shipped. Unknown stored
 * values sanitize to the default.
 */
object BrowserCacheMode {
    const val DEFAULT_MODE = -1
    const val PREFER_SAVED_MODE = 1
    const val ALWAYS_FRESH_MODE = 2

    val MODES = listOf(DEFAULT_MODE, PREFER_SAVED_MODE, ALWAYS_FRESH_MODE)

    /** The next mode in the menu cycle, wrapping at the end. */
    fun next(currentMode: Int): Int {
        val index = MODES.indexOf(sanitize(currentMode))
        return MODES[(index + 1) % MODES.size]
    }

    /**
     * A known mode; [DEFAULT_MODE] for anything
     * else, so a stale or hand-edited prefs value
     * can never hand the WebView a bogus mode.
     */
    fun sanitize(mode: Int): Int = if (mode in MODES) mode else DEFAULT_MODE

    /** The mode this session actually loads with. */
    fun effective(
        storedMode: Int,
        allowCacheChoice: Boolean,
    ): Int = if (allowCacheChoice) sanitize(storedMode) else DEFAULT_MODE

    /** Human-readable name for a mode, for menu and announcements. */
    fun displayName(mode: Int): String =
        when (sanitize(mode)) {
            PREFER_SAVED_MODE -> "Prefer saved pages"
            ALWAYS_FRESH_MODE -> "Always fresh"
            else -> "Default"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(mode: Int): String = "🗄 Cache: ${displayName(mode)}"

    /**
     * Plain-language announcement after a change.
     * While private mode is on the new choice is
     * only stored, not applied — private mode keeps
     * bypassing the cache until it is turned off —
     * and the announcement says so rather than
     * promising an effect that has not happened.
     */
    fun announcement(
        mode: Int,
        privateModeOn: Boolean,
    ): String =
        if (privateModeOn) {
            "Cache ${displayName(mode)} when private is off"
        } else {
            "Cache ${displayName(mode)}"
        }
}
