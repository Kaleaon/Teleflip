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
    private val ALLOWED_SCHEMES = setOf("http", "https", "tg")
    private val DOMAIN_LABEL = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
    private val ALPHA_TLD = Regex("^[A-Za-z]{2,63}$")
    private const val MAX_DOMAIN_LENGTH = 253
    private const val MAX_PORT = 65535

    fun normalizeUrl(url: String): String? {
        if (url.any { it.isISOControl() }) return null
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd >= 0) {
            val prefix = trimmed.substring(0, schemeEnd)
            if (prefix.none { it in "/?#" }) {
                val scheme = prefix.lowercase()
                if (scheme !in ALLOWED_SCHEMES) return null
                val remainder = trimmed.substring(schemeEnd + 3)
                if (remainder.isEmpty()) return null
                if (scheme != "tg" && extractHost(remainder).isEmpty()) return null
                return trimmed
            }
        }

        val authority = trimmed.substringBefore('/').substringBefore('?').substringBefore('#')
        if (!isValidSchemelessAuthority(authority)) return null
        return "https://$trimmed"
    }

    fun route(
        url: String,
        webViewAvailable: Boolean,
        mode: LinkRoutingMode = LinkRoutingMode.DEFAULT,
    ): LinkDestination {
        val normalized = normalizeUrl(url) ?: return LinkDestination.Unsupported
        val scheme = normalized.substringBefore("://").lowercase()
        if (scheme == "tg") return LinkDestination.TelegramInternal
        val host = extractHost(normalized.substringAfter("://"))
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

    private fun isValidSchemelessAuthority(authority: String): Boolean {
        if (authority.isEmpty() || '@' in authority) return false
        val colonIndex = authority.indexOf(':')
        val host =
            if (colonIndex >= 0) {
                if (authority.indexOf(':', colonIndex + 1) >= 0) return false
                val portStr = authority.substring(colonIndex + 1)
                if (!isValidPort(portStr)) return false
                authority.substring(0, colonIndex)
            } else {
                authority
            }
        return isValidDottedDomain(host)
    }

    private fun isValidPort(portStr: String): Boolean {
        if (portStr.isEmpty() || portStr.any { it !in '0'..'9' }) return false
        val port = portStr.toIntOrNull() ?: return false
        return port in 1..MAX_PORT
    }

    private fun isValidDottedDomain(host: String): Boolean {
        if (host.length > MAX_DOMAIN_LENGTH || '.' !in host) return false
        val labels = host.split('.')
        if (labels.size < 2) return false
        if (!ALPHA_TLD.matches(labels.last())) return false
        return labels.all { DOMAIN_LABEL.matches(it) }
    }

    private fun extractHost(afterScheme: String): String {
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        return hostPort.substringBefore(':').lowercase()
    }
}
