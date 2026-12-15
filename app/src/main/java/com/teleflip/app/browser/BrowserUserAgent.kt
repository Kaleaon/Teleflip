package com.teleflip.app.browser

/**
 * User-agent presets for the browser (Via-browser parity),
 * kept pure so the choice is unit-testable without a WebView.
 *
 * [DEFAULT] sends the WebView's own agent — no override — so
 * sites see the phone as it is. [DESKTOP] reuses the existing
 * desktop-mode agent and wide viewport, [IPHONE] presents an
 * iPhone Safari agent at phone width, and [TABLET] presents an
 * Android tablet Chrome agent (no "Mobile" token, which is
 * what sites key their phone/tablet split on) with the wide
 * viewport. Versions are deliberately generic, as in
 * [BrowserDesktopMode]: a stale-but-plausible agent ages better
 * than a fake bleeding-edge one.
 *
 * The stored [id] is stable. [fromId] migrates installs from
 * before presets existed: with no stored id, the old
 * desktop-mode boolean decides, so a phone that had desktop
 * mode on keeps it as the [DESKTOP] preset.
 */
enum class BrowserUserAgent(
    val id: String,
    val label: String,
    val userAgentOverride: String?,
    val wideViewport: Boolean,
) {
    DEFAULT("default", "Phone (default)", null, false),
    DESKTOP("desktop", "Desktop", BrowserDesktopMode.DESKTOP_USER_AGENT, true),
    IPHONE(
        "iphone",
        "iPhone Safari",
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) " +
            "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
        false,
    ),
    TABLET(
        "tablet",
        "Android tablet",
        "Mozilla/5.0 (Linux; Android 13; SM-X710) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        true,
    ),
    ;

    /** The agent to present: this preset's override, else the WebView default. */
    fun userAgentFor(defaultUserAgent: String): String = userAgentOverride ?: defaultUserAgent

    companion object {
        fun fromId(
            id: String?,
            desktopModeEnabled: Boolean,
        ): BrowserUserAgent =
            entries.firstOrNull { it.id == id }
                ?: if (desktopModeEnabled) DESKTOP else DEFAULT
    }
}
