package com.teleflip.app.browser

/**
 * User preference for routing plain http/https outbound links.
 *
 * Kept pure JVM so routing decisions stay unit-testable without Android.
 */
enum class LinkRoutingMode(
    val id: String,
    val label: String,
) {
    IN_APP_BROWSER("in_app", "In-app browser"),
    NATIVE_APPS_FIRST("native_first", "Native apps first"),
    EXTERNAL_BROWSER("external_browser", "External browser"),
    ;

    companion object {
        val DEFAULT: LinkRoutingMode = IN_APP_BROWSER

        fun fromId(id: String?): LinkRoutingMode = values().firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * Pure routing decision for a URL tapped in Teleflip: where should it open?
 *
 * Kept free of Android imports so it is unit-testable on the JVM. The caller
 * (TelegramFeatureMenus.browse) owns the actual navigation; this object only
 * answers the top-level question. [webViewAvailable] is injected — never read
 * here — so tests can cover both device shapes.
 */
sealed interface LinkDestination {
    /** Plain http/https link, System WebView present: open in BrowserActivity. */
    data object InAppBrowser : LinkDestination

    /**
     * Plain http/https link with [LinkRoutingMode.NATIVE_APPS_FIRST] and System WebView
     * present: try launching a non-browser native app first, falling back to BrowserActivity.
     */
    data object NativeAppOrInAppBrowser : LinkDestination

    /** Plain http/https link: open via external ACTION_VIEW handler. */
    data object ExternalBrowser : LinkDestination

    /**
     * tg:// links and t.me / telegram.me links: the dispatcher's internal
     * handling (invite / linked message / @user), with the system ACTION_VIEW
     * fall-through at its bottom for anything it does not recognise — which is
     * also how tg:// links are handled today.
     */
    data object TelegramInternal : LinkDestination

    /** Any other scheme: today's "Unsupported link type" toast. */
    data object Unsupported : LinkDestination
}

object LinkRouter {
    private val TELEGRAM_HOSTS = setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")

    fun route(
        url: String,
        webViewAvailable: Boolean,
        mode: LinkRoutingMode = LinkRoutingMode.DEFAULT,
    ): LinkDestination {
        if (!url.contains("://")) {
            // Schemeless form ("t.me/username"): the form Telegram itself
            // linkifies in messages and the form a keypad user types into
            // "Open a Telegram link". Only a Telegram host is internal —
            // anything else stays unsupported, never a guessed scheme.
            val host =
                url
                    .substringBefore("/")
                    .substringBefore("?")
                    .substringBefore(":")
                    .substringAfter("@")
                    .lowercase()
            if (host in TELEGRAM_HOSTS) return LinkDestination.TelegramInternal
            return LinkDestination.Unsupported
        }
        val scheme = url.substringBefore(":").lowercase()
        if (scheme != "http" && scheme != "https" && scheme != "tg") return LinkDestination.Unsupported
        if (scheme == "tg") return LinkDestination.TelegramInternal
        val host =
            url
                .substringAfter("://")
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore(":")
                .substringAfter("@")
                .lowercase()
        if (host in TELEGRAM_HOSTS) return LinkDestination.TelegramInternal
        return when (mode) {
            LinkRoutingMode.EXTERNAL_BROWSER -> LinkDestination.ExternalBrowser
            LinkRoutingMode.NATIVE_APPS_FIRST ->
                if (webViewAvailable) {
                    LinkDestination.NativeAppOrInAppBrowser
                } else {
                    LinkDestination.ExternalBrowser
                }
            LinkRoutingMode.IN_APP_BROWSER ->
                if (webViewAvailable) {
                    LinkDestination.InAppBrowser
                } else {
                    LinkDestination.ExternalBrowser
                }
        }
    }
}
