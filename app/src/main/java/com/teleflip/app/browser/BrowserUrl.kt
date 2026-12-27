package com.teleflip.app.browser

import java.net.URLEncoder

/**
 * Normalises raw address-bar text into a URL the WebView can load.
 *
 * - `example.com` -> `https://example.com`
 * - `https://example.com` / `http://example.com` -> unchanged
 * - `//example.com` -> `https://example.com`
 * - `localhost:8000`, `[::1]:8000`, `myserver:8080` -> a URL, not a
 *   search: a host with a port is an address even without a dot in
 *   it, and loopback spellings get http (a local dev server rarely
 *   speaks https)
 * - bare search text (spaces, or no dot) -> a search URL
 * - blank input -> null (caller shows an error, loads nothing)
 */
object BrowserUrl {
    private val hostPort = Regex("""^([A-Za-z0-9-]+):([0-9]{1,5})([/?#].*)?$""")
    private val ipv6Literal = Regex("""^\[([0-9A-Fa-f:.]+)](?::([0-9]{1,5}))?([/?#].*)?$""")
    private val localhost = Regex("""^localhost([/?#].*)?$""", RegexOption.IGNORE_CASE)

    fun normalize(
        raw: String,
        engine: BrowserSearchEngine = BrowserSearchEngine.DEFAULT,
    ): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.contains(' ')) return search(text, engine)
        if (text.contains("://")) return text
        if (text.startsWith("//")) {
            val inner = text.drop(2)
            return if ('.' in inner || bareHostScheme(inner) != null) {
                "https:$text"
            } else {
                search(text, engine)
            }
        }
        bareHostScheme(text)?.let { return "$it://$text" }
        if (!text.contains('.')) return search(text, engine)
        return if (isLoopbackIpv4(text)) "http://$text" else "https://$text"
    }

    private fun search(
        text: String,
        engine: BrowserSearchEngine,
    ): String = engine.searchBase + URLEncoder.encode(text, Charsets.UTF_8.name())

    /**
     * The scheme for a dotless address typed bare, or null when the
     * text is not one: localhost, an IPv6 literal, or a named host
     * with a valid port. A colon alone does not make an address —
     * `hello:world` and an out-of-range port stay searches, as does
     * a numeric host (`12:30` is a time, not a server).
     */
    private fun bareHostScheme(text: String): String? {
        if (localhost.matches(text)) return "http"
        ipv6Literal.matchEntire(text)?.let { match ->
            val inside = match.groupValues[1]
            val port = match.groupValues[2]
            if (':' !in inside || !isValidPort(port)) return null
            return if (isLoopbackIpv6(inside)) "http" else "https"
        }
        val match = hostPort.matchEntire(text) ?: return null
        val host = match.groupValues[1]
        if (host.none { it.isLetter() } || !isValidPort(match.groupValues[2])) return null
        return if (host.equals("localhost", ignoreCase = true)) "http" else "https"
    }

    private fun isValidPort(port: String): Boolean = port.isEmpty() || port.toIntOrNull() in 1..65535

    private fun isLoopbackIpv6(inside: String): Boolean =
        inside == "::1" ||
            inside == "0:0:0:0:0:0:0:1" ||
            inside.lowercase().startsWith("::ffff:127.")

    private fun isLoopbackIpv4(text: String): Boolean {
        val host = text.substringBefore(':').substringBefore('/').substringBefore('?')
        val octets = host.split('.')
        return octets.size == 4 &&
            octets[0] == "127" &&
            octets.all { it.toIntOrNull() in 0..255 }
    }
}
