package com.teleflip.app.browser

/**
 * Pure routing decision for a URL tapped in Teleflip: where should it open?
 *
 * Kept free of Android imports so it is unit-testable on the JVM. The caller
 * (TelegramFeatureMenus.browse) owns the actual navigation; this object only
 * answers the top-level question. [webViewAvailable] is injected — never read
 * here — so tests can cover both device shapes.
 *
 * Behaviour matches today's browse() exactly, except the one changed hop:
 * a plain http/https link goes to the in-app browser when a System WebView is
 * present, instead of always leaving the app via ACTION_VIEW.
 */
sealed interface LinkDestination {
    /** Plain http/https link, System WebView present: open in BrowserActivity. */
    data object InAppBrowser : LinkDestination

    /** Plain http/https link, no System WebView: today's ACTION_VIEW fall-through. */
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
        return if (webViewAvailable) LinkDestination.InAppBrowser else LinkDestination.ExternalBrowser
    }
}
