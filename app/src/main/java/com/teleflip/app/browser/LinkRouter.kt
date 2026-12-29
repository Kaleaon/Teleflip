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
    ): LinkDestination {
        val normalized = normalizeUrl(url) ?: return LinkDestination.Unsupported
        val scheme = normalized.substringBefore("://").lowercase()
        if (scheme == "tg") return LinkDestination.TelegramInternal
        val host = extractHost(normalized.substringAfter("://"))
        if (host in TELEGRAM_HOSTS) return LinkDestination.TelegramInternal
        return if (webViewAvailable) LinkDestination.InAppBrowser else LinkDestination.ExternalBrowser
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
