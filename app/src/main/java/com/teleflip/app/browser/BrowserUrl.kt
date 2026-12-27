package com.teleflip.app.browser

import java.net.URLEncoder

/**
 * Normalises raw address-bar text into a URL the WebView can load.
 *
 * - `example.com` -> `https://example.com`
 * - `https://example.com` / `http://example.com` -> unchanged
 * - `//example.com` -> `https://example.com`
 * - a scheme typed without its proper slashes (`https:example.com`,
 *   `https:/example.com`, `https:///example.com`, backslash forms)
 *   is repaired to `https://example.com` — on a keypad the slashes
 *   are the easy part to fumble, and the scheme already says intent
 * - `localhost:8000`, `[::1]:8000`, `myserver:8080` -> a URL, not a
 *   search: a host with a port is an address even without a dot in
 *   it, and loopback spellings get http (a local dev server rarely
 *   speaks https)
 * - bare search text (spaces, or no dot) -> a search URL
 * - scheme and host are lowercased (they are case-insensitive, and
 *   history/bookmark identity compares the normalised form, so
 *   `HTTPS://EXAMPLE.COM` must not duplicate `https://example.com`);
 *   userinfo, path, query and fragment keep their case
 * - tabs/newlines from a pasted, line-wrapped address are joined
 *   back up; between search words they act as the space they are
 * - a trailing root dot on the host (`example.com.`) and the
 *   scheme's own default port (`:443` on https, `:80` on http)
 *   are dropped, an empty port colon and leading-zero ports are
 *   canonicalised — same page, one stored form, so history and
 *   bookmarks do not duplicate it; the other scheme's port is a
 *   different origin and stays
 * - a backslash where the path slash belongs is a path separator
 *   (http/https), not part of the host, and `.`/`..` path segments
 *   (percent-encoded dots included) resolve the way the loader
 *   resolves them; empty segments and query/fragment content stay
 * - percent-encoding has one stored form: an encoded unreserved
 *   character (`%7e`) is the character itself (`~`) and hex digits
 *   are uppercase (`%2f` -> `%2F`, still encoded — a reserved
 *   character is data, not syntax); a stray `%` stays as typed
 * - a numeric IPv4 host in the loader's other spellings (octal
 *   `0177.0.0.1`, hex `0x7f.0.0.1`, short `127.1`) is stored as
 *   the dotted quad it resolves to, and a loopback spelling
 *   typed bare earns http like `127.0.0.1` does
 * - blank input -> null (caller shows an error, loads nothing)
 */
object BrowserUrl {
    private val hostPort = Regex("""^([A-Za-z0-9-]+):([0-9]{1,5})([/?#\\].*)?$""")
    private val ipv6Literal = Regex("""^\[([0-9A-Fa-f:.]+)](?::([0-9]{1,5}))?([/?#\\].*)?$""")
    private val localhost =
        Regex("""^localhost\.?(?::([0-9]{1,5}))?([/?#\\].*)?$""", RegexOption.IGNORE_CASE)
    private val schemeSlashes = Regex("""^(https?):[/\\]*(.*)$""", RegexOption.IGNORE_CASE)

    fun normalize(
        raw: String,
        engine: BrowserSearchEngine = BrowserSearchEngine.DEFAULT,
    ): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val text = joinPastedWrapping(trimmed)
        if (text.contains(' ')) return search(text, engine)
        repairSchemeSlashes(text)?.let { return canonicalSchemeAndHost(it) }
        if (text.contains("://")) return canonicalSchemeAndHost(text)
        if (text.startsWith("//")) {
            val inner = text.drop(2)
            return if ('.' in inner || bareHostScheme(inner) != null) {
                canonicalSchemeAndHost("https:$text")
            } else {
                search(text, engine)
            }
        }
        bareHostScheme(text)?.let { return canonicalSchemeAndHost("$it://$text") }
        if (!text.contains('.')) return search(text, engine)
        val scheme = if (isLoopbackIpv4(text)) "http" else "https"
        return canonicalSchemeAndHost("$scheme://$text")
    }

    /**
     * `https:example.com` with the slashes missing, single, tripled
     * or backslashed, rebuilt with the proper pair. Only http/https
     * (the schemes the browser loads) and only when a host follows:
     * a bare `https:` has nothing to load and stays a search.
     */
    private fun repairSchemeSlashes(text: String): String? {
        val match = schemeSlashes.matchEntire(text) ?: return null
        val rest = match.groupValues[2]
        if (rest.isEmpty() || !(rest[0].isLetterOrDigit() || rest[0] == '[')) return null
        return "${match.groupValues[1]}://$rest"
    }

    /**
     * A pasted address can arrive line-wrapped: tabs/newlines inside
     * it are wrapping, not content, so they join back up. Between
     * search words the same characters are just whitespace, so when
     * joining would merge a search into one word they become spaces.
     */
    private fun joinPastedWrapping(text: String): String {
        if (text.none { it == '\t' || it == '\n' || it == '\r' }) return text
        val joined = text.filterNot { it == '\t' || it == '\n' || it == '\r' }
        val addressLike =
            joined.contains("://") ||
                joined.startsWith("//") ||
                '.' in joined ||
                bareHostScheme(joined) != null
        return if (addressLike && ' ' !in joined) {
            joined
        } else {
            text.replace(Regex("[\\t\\r\\n]+"), " ")
        }
    }

    /** Lowercase the scheme and host of a `scheme://` URL, nothing else. */
    private fun canonicalSchemeAndHost(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url
        val scheme = url.substring(0, schemeEnd).lowercase()
        val rest = url.substring(schemeEnd + 3)
        val authorityEnd =
            rest.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
                .let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        val suffix = rest.substring(authorityEnd)
        val userinfoEnd = authority.lastIndexOf('@')
        val userinfo = if (userinfoEnd >= 0) authority.substring(0, userinfoEnd + 1) else ""
        val hostPort = authority.substring(userinfo.length)
        val hostEnd =
            if (hostPort.startsWith("[")) {
                hostPort.indexOf(']').let { if (it < 0) hostPort.length else it + 1 }
            } else {
                hostPort.indexOf(':').let { if (it < 0) hostPort.length else it }
            }
        val typedHost = hostPort.substring(0, hostEnd).lowercase().removeSuffix(".")
        val host = canonicalIpv4Host(typedHost) ?: typedHost
        val port = canonicalPort(scheme, hostPort.substring(hostEnd))
        return "$scheme://$userinfo$host$port${canonicalPath(suffix)}"
    }

    /**
     * The port part of an authority (`""` or `:digits`), canonical:
     * an empty colon vanishes, leading zeros go, and the scheme's
     * own default port is dropped. Anything not plain digits is
     * left as typed — judging it is the loader's job, not identity's.
     */
    private fun canonicalPort(
        scheme: String,
        portPart: String,
    ): String {
        if (portPart.isEmpty()) return ""
        val digits = portPart.drop(1)
        if (digits.isEmpty()) return ""
        val value = digits.toIntOrNull() ?: return portPart
        val isDefault =
            (scheme == "https" && value == 443) || (scheme == "http" && value == 80)
        return if (isDefault) "" else ":$value"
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
        localhost.matchEntire(text)?.let { match ->
            return if (isValidPort(match.groupValues[1])) "http" else null
        }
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
        val host =
            text.substringBefore(':').substringBefore('/').substringBefore('\\')
                .substringBefore('?').substringBefore('#').removeSuffix(".")
        return canonicalIpv4Host(host.lowercase())?.startsWith("127.") == true
    }
}

/**
 * A numeric IPv4 host as the dotted quad the loader resolves it
 * to, or null when the host is not one: 1-4 dot-separated parts
 * in decimal, octal (leading zero) or hex (`0x`), every part but
 * the last a byte, the last filling the remaining bytes
 * (`127.1` is `127.0.0.1`). Out-of-range numeric text is not an
 * address the loader resolves that way, so it stays as typed.
 */
private fun canonicalIpv4Host(host: String): String? {
    val parts = host.split('.')
    if (parts.size > 4 || parts.any { it.isEmpty() }) return null
    val values = parts.map { parseIpv4Part(it) ?: return null }
    if (values.dropLast(1).any { it > 255 }) return null
    val lastLimit = 1L shl (8 * (5 - values.size))
    if (values.last() >= lastLimit) return null
    val bytes = values.dropLast(1).map { it.toInt() }.toMutableList()
    var last = values.last()
    val tail = mutableListOf<Int>()
    repeat(4 - bytes.size) {
        tail.add(0, (last and 0xFF).toInt())
        last = last shr 8
    }
    return (bytes + tail).joinToString(".")
}

private fun parseIpv4Part(part: String): Long? {
    // toLongOrNull would take a sign; an address part is digits.
    if (!part[0].isDigit()) return null
    return when {
        part.startsWith("0x") -> part.drop(2).ifEmpty { "0" }.toLongOrNull(16)
        part.length > 1 && part.startsWith("0") -> part.toLongOrNull(8)
        else -> part.toLongOrNull(10)
    }
}

/**
 * The path part of a URL suffix, canonical: backslashes become
 * the slashes they were typed for, percent-encoding takes its
 * one stored form, and dot segments resolve. Query and fragment
 * are content: only their percent-encoding is canonicalised.
 */
private fun canonicalPath(suffix: String): String {
    val tailStart =
        suffix.indexOfFirst { it == '?' || it == '#' }
            .let { if (it < 0) suffix.length else it }
    val path = normalizePercentEncoding(suffix.substring(0, tailStart).replace('\\', '/'))
    val tail = normalizePercentEncoding(suffix.substring(tailStart))
    if (path.isEmpty()) return tail
    return removeDotSegments(path) + tail
}

/**
 * One stored form for percent-encoding: an encoded unreserved
 * character decodes to the character itself, a reserved one
 * stays encoded with uppercase hex, and a `%` not followed by
 * two hex digits is content and passes through as typed.
 */
private fun normalizePercentEncoding(text: String): String {
    if ('%' !in text) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val hex = if (text[i] == '%' && i + 2 < text.length) text.substring(i + 1, i + 3) else ""
        val value = hex.toIntOrNull(16)
        if (value == null) {
            out.append(text[i])
            i++
        } else {
            val decoded = value.toChar()
            // ASCII unreserved only: a byte of a UTF-8 sequence
            // (%C3%A9) is not a character on its own.
            val unreserved =
                decoded in 'A'..'Z' || decoded in 'a'..'z' || decoded in '0'..'9' ||
                    decoded in "-._~"
            if (unreserved) {
                out.append(decoded)
            } else {
                out.append('%').append(hex.uppercase())
            }
            i += 3
        }
    }
    return out.toString()
}

private fun removeDotSegments(path: String): String {
    val kept = mutableListOf<String>()
    var trailingSlash = false
    for (segment in path.split('/').drop(1)) {
        when {
            isDoubleDotSegment(segment) -> {
                if (kept.isNotEmpty()) kept.removeAt(kept.lastIndex)
                trailingSlash = true
            }
            isSingleDotSegment(segment) -> trailingSlash = true
            else -> {
                kept.add(segment)
                trailingSlash = false
            }
        }
    }
    val joined = "/" + kept.joinToString("/")
    return if (trailingSlash && !joined.endsWith("/")) "$joined/" else joined
}

private fun isSingleDotSegment(segment: String): Boolean = segment == "." || segment.equals("%2e", ignoreCase = true)

private fun isDoubleDotSegment(segment: String): Boolean =
    segment == ".." ||
        segment.equals(".%2e", ignoreCase = true) ||
        segment.equals("%2e.", ignoreCase = true) ||
        segment.equals("%2e%2e", ignoreCase = true)
