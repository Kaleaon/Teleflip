package com.teleflip.app.browser

/**
 * Boolean toggle policies for the in-app browser
 * (Via-browser parity), kept pure so the effective-state,
 * reload, and wording rules for all fourteen browser
 * boolean settings are unit-testable without a WebView.
 *
 * Each policy's [miniAppDefault] is the platform default
 * TeleFlip has always shipped, so a mini-app session
 * ([allowToggle] false) always keeps the exact behaviour
 * it shipped with whatever the stored choice says.
 */
enum class BrowserBooleanTogglePolicy(
    val miniAppDefault: Boolean,
    val reloadOnToggle: Boolean,
    private val onMenuLabel: String,
    private val offMenuLabel: String,
    private val onAnnouncement: String,
    private val offAnnouncement: String,
) {
    KEEP_SCREEN_ON(
        miniAppDefault = false,
        reloadOnToggle = false,
        onMenuLabel = "💡 Keep screen on: on",
        offMenuLabel = "💡 Keep screen on: off",
        onAnnouncement = "Screen will stay on in the browser",
        offAnnouncement = "Screen timeout back to normal",
    ),
    COOKIES(
        miniAppDefault = true,
        reloadOnToggle = true,
        onMenuLabel = "🍪 Cookies: on",
        offMenuLabel = "🍪 Cookies: off",
        onAnnouncement = "Cookies on — sites can keep you signed in",
        offAnnouncement = "Cookies off — sites may sign you out",
    ),
    THIRD_PARTY_COOKIES(
        miniAppDefault = false,
        reloadOnToggle = true,
        onMenuLabel = "🍪 Third-party cookies: on",
        offMenuLabel = "🍪 Third-party cookies: off",
        onAnnouncement = "Third-party cookies on — embedded content can remember you",
        offAnnouncement = "Third-party cookies off — embedded content cannot track you",
    ),
    DOM_STORAGE(
        miniAppDefault = true,
        reloadOnToggle = true,
        onMenuLabel = "💾 DOM storage: on",
        offMenuLabel = "💾 DOM storage: off",
        onAnnouncement = "DOM storage on — sites can store data on the phone",
        offAnnouncement = "DOM storage off — sites cannot store data; some may break",
    ),
    MEDIA_AUTOPLAY(
        miniAppDefault = false,
        reloadOnToggle = true,
        onMenuLabel = "▶️ Media autoplay: on",
        offMenuLabel = "▶️ Media autoplay: off",
        onAnnouncement = "Media autoplay on — sites can play audio and video on their own",
        offAnnouncement = "Media autoplay off — audio and video wait for a key press",
    ),
    SAFE_BROWSING(
        miniAppDefault = true,
        reloadOnToggle = true,
        onMenuLabel = "🛡️ Safe browsing: on",
        offMenuLabel = "🛡️ Safe browsing: off",
        onAnnouncement = "Safe browsing on — known dangerous sites are blocked",
        offAnnouncement = "Safe browsing off — sites are not checked for danger",
    ),
    MIXED_CONTENT(
        miniAppDefault = false,
        reloadOnToggle = true,
        onMenuLabel = "🔓 Mixed content: on",
        offMenuLabel = "🔓 Mixed content: off",
        onAnnouncement = "Mixed content on — insecure parts of secure pages can load",
        offAnnouncement = "Mixed content off — insecure parts of secure pages are blocked",
    ),
    OFFLINE_MODE(
        miniAppDefault = false,
        reloadOnToggle = true,
        onMenuLabel = "📴 Offline mode: on",
        offMenuLabel = "📴 Offline mode: off",
        onAnnouncement = "Offline mode on — only pages already saved on the phone will load",
        offAnnouncement = "Offline mode off — pages load from the network again",
    ),
    POPUPS(
        miniAppDefault = false,
        reloadOnToggle = true,
        onMenuLabel = "🪟 Pop-up windows: on",
        offMenuLabel = "🪟 Pop-up windows: off",
        onAnnouncement = "Pop-up windows on — pages can open extra windows by themselves",
        offAnnouncement = "Pop-up windows off — pages cannot open extra windows by themselves",
    ),
    CONTENT_ACCESS(
        miniAppDefault = true,
        reloadOnToggle = true,
        onMenuLabel = "📂 Content access: on",
        offMenuLabel = "📂 Content access: off",
        onAnnouncement = "Content access on — pages can load data other apps publish",
        offAnnouncement = "Content access off — pages cannot load data other apps publish",
    ),
    SCROLL_BARS(
        miniAppDefault = true,
        reloadOnToggle = false,
        onMenuLabel = "↕️ Scroll bars: On",
        offMenuLabel = "↕️ Scroll bars: Off",
        onAnnouncement = "Scroll bars on — page position shows while scrolling",
        offAnnouncement = "Scroll bars off — pages use the full screen width",
    ),
    EDGE_GLOW(
        miniAppDefault = true,
        reloadOnToggle = false,
        onMenuLabel = "🌟 Edge glow: On",
        offMenuLabel = "🌟 Edge glow: Off",
        onAnnouncement = "Edge glow on — page ends glow when scrolled past",
        offAnnouncement = "Edge glow off — page ends stay plain",
    ),
    SCROLL_BAR_FADING(
        miniAppDefault = true,
        reloadOnToggle = false,
        onMenuLabel = "📜 Scroll bar fading: On",
        offMenuLabel = "📜 Scroll bar fading: Off",
        onAnnouncement = "Scroll bar fading on — bars fade when not scrolling",
        offAnnouncement = "Scroll bar fading off — bars stay visible",
    ),
    FIT_PAGE_WIDTH(
        miniAppDefault = false,
        reloadOnToggle = true,
        onMenuLabel = "↔️ Fit page width: On",
        offMenuLabel = "↔️ Fit page width: Off",
        onAnnouncement = "Fit page width on — wide pages zoom out to fit the screen",
        offAnnouncement = "Fit page width off — pages render at phone width",
    ),
    ;

    /** The value this session actually renders with. */
    fun effective(
        storedEnabled: Boolean,
        allowToggle: Boolean,
    ): Boolean = if (allowToggle) storedEnabled else miniAppDefault

    /** Menu label carrying the current choice. */
    fun menuLabel(enabled: Boolean): String = if (enabled) onMenuLabel else offMenuLabel

    /** Plain-language announcement after a change. */
    fun announcement(enabled: Boolean): String = if (enabled) onAnnouncement else offAnnouncement
}
