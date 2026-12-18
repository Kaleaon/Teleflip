package com.teleflip.app.browser

/**
 * Pure classification for a deep-link URL delivered to MainActivity via
 * ACTION_VIEW: is it a proxy link, a Telegram channel/user link, or
 * something else entirely?
 *
 * Kept free of Android imports so it is unit-testable on the JVM — the
 * same split as LinkRouter. MainActivity owns the action (proxy path,
 * in-app open, ignore); this object only answers the top-level question.
 *
 * Why it exists (Joe-reported bug, Dec 2 2026: "Flip cant open that
 * link"): MainActivity used to send ANY tg:// or t.me URI to
 * handleDeepLinkProxy, which errored "Invalid proxy link: missing
 * server" for a channel link and never opened the chat. Proxy links
 * keep the proxy path; Telegram links open in-app.
 */
sealed interface DeepLinkDestination {
    /** tg://proxy, tg://socks, t.me/proxy, t.me/socks: the proxy path. */
    data object Proxy : DeepLinkDestination

    /**
     * t.me / telegram.me channel/user/invite/message links, and
     * tg://resolve?domain=: open in-app via TelegramFeatureMenus.
     */
    data object TelegramInternal : DeepLinkDestination

    /** tg://login?token=...: QR login confirmation for another device. */
    data object QrLogin : DeepLinkDestination

    /** Anything else: not a TeleFlip deep link; leave it alone. */
    data object Other : DeepLinkDestination
}

object DeepLinkRouter {
    private val TELEGRAM_HOSTS = setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")
    private val TG_PROXY_HOSTS = setOf("proxy", "socks")
    private val TG_INTERNAL_HOSTS = setOf("resolve", "boost", "addlist")

    fun classify(url: String): DeepLinkDestination {
        val trimmed = url.trim()
        if (!trimmed.contains("://")) {
            // Schemeless form ("t.me/username"): the form Telegram
            // linkifies in messages. Only a Telegram host is internal —
            // anything else stays unsupported, never a guessed scheme.
            val host =
                trimmed
                    .substringBefore("/")
                    .substringBefore("?")
                    .substringBefore(":")
                    .substringAfter("@")
                    .lowercase()
            return if (host in TELEGRAM_HOSTS) DeepLinkDestination.TelegramInternal else DeepLinkDestination.Other
        }
        val scheme = trimmed.substringBefore(":").lowercase()
        val rest = trimmed.substringAfter("://")
        val host =
            rest
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore(":")
                .substringAfter("@")
                .lowercase()
        val firstPath =
            rest
                .substringAfter("/", "")
                .substringBefore("/")
                .substringBefore("?")
                .lowercase()
        if (scheme == "tg") return classifyTgScheme(host)
        if (scheme != "http" && scheme != "https") return DeepLinkDestination.Other
        if (host !in TELEGRAM_HOSTS) return DeepLinkDestination.Other
        if (firstPath in TG_PROXY_HOSTS) return DeepLinkDestination.Proxy
        return DeepLinkDestination.TelegramInternal
    }

    private fun classifyTgScheme(host: String): DeepLinkDestination =
        when (host) {
            in TG_PROXY_HOSTS -> DeepLinkDestination.Proxy
            "login" -> DeepLinkDestination.QrLogin
            in TG_INTERNAL_HOSTS -> DeepLinkDestination.TelegramInternal
            else -> DeepLinkDestination.Other
        }
}
