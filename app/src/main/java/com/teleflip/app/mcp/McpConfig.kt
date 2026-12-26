package com.teleflip.app.mcp

import java.net.IDN
import java.net.URI

/**
 * MCP client configuration (Phase 3a, Route B — hand-rolled JSON-RPC).
 *
 * Pure Kotlin: no Android imports, so this file is covered by plain-JUnit
 * tests. The server URL is stored plain (a URL is not a secret); the bearer
 * token is encrypted at rest by [com.teleflip.app.storage.McpStorage] via
 * `ProxyStorage.encrypt` — never store it plain yourself.
 */
data class McpConfig(
    val serverUrl: String,
    val bearerToken: String,
    val enabled: Boolean,
) {
    companion object {
        private const val MAX_BEARER_TOKEN_CHARS = 8192

        /**
         * Normalise a user-typed server address to the base URL the client
         * posts to (with `/mcp` appended by [McpClient] when absent).
         *
         * - blank → null
         * - no scheme → `https://` is prepended (never silently `http://`)
         * - `http://` is allowed only for a local host (`localhost`,
         *   loopback, the `0.0.0.0/8` "this host" range a dev
         *   server log names, and the RFC 1918 private ranges
         *   `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16` as
         *   literals, plus their IPv6 counterparts: `::`, `::1`,
         *   the unique-local `fc00::/7`, and IPv4-mapped
         *   literals wrapping a local IPv4 address) — the
         *   dev-server case
         * - userinfo (`user:pass@`) → null: it would be silently
         *   dropped when the URL is rebuilt, so credentials typed
         *   into the address must not vanish unnoticed (the bearer
         *   token has its own field)
         * - a port outside 1..65535, or a bare colon with no port
         *   after it → null (it could never connect as typed)
         * - a trailing-dot host (`localhost.`) is the same host in
         *   fully-qualified form: the dot is stripped so it judges
         *   and stores as the plain name
         * - the scheme's default port (`https` 443, `http` 80) is
         *   stripped for the same reason; any other port is a real
         *   choice and is kept
         * - a host label over 63 chars or a host over 253 → null
         *   (DNS can never resolve it)
         * - a host made only of numbers that is not a plain
         *   dotted quad (one big integer, a hex form, a
         *   leading-zero octet) → null: resolvers disagree on
         *   what address it names, so it could land on a
         *   different host than the one typed
         * - an IPv6 zone suffix (`[fd00::1%25eth0]`) → null: the
         *   zone names an interface on the machine the address
         *   was copied from, and the client's URL connection
         *   cannot use it, so it would save and only fail at
         *   first connect
         * - a unicode (IDN) host is converted to its punycode
         *   A-label form and stored as that, except the
         *   transitional-deviation characters (ß, ς, ZWJ,
         *   ZWNJ) → null: the platform IDN conversion maps
         *   those to a different name than the modern one,
         *   so converting would point the client at a host
         *   other than the one typed
         * - a path other than ``, `/` or `/mcp` → null (the client owns
         *   the path); a query or fragment → null
         * - trailing `/` is stripped; a trailing `/mcp` is kept
         */
        fun normalizeServerUrl(raw: String): String? {
            val uri = parseServerUri(raw) ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase()?.removeSuffix(".") ?: return null
            if (host.isBlank() || '%' in host || !isResolvableHostShape(host)) return null
            if (hasRejectedParts(uri)) return null
            if (scheme == "http" && !isLocalHost(host)) return null
            val normalizedPath = normalizePath(uri.path ?: "") ?: return null
            val port = portSuffix(scheme, uri.port)
            // An IPv6 literal needs its brackets in a URL; some
            // URI implementations hand the host back without them.
            val displayHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
            return "$scheme://$displayHost$port$normalizedPath"
        }

        // Userinfo would be dropped on rebuild, an out-of-range
        // port could never connect, and the client owns the path
        // so a query/fragment has nowhere to go.
        private fun hasRejectedParts(uri: URI): Boolean =
            uri.rawUserInfo != null ||
                (uri.port != -1 && uri.port !in 1..65535) ||
                // A bare trailing colon promises a port that is
                // not there; URI parses it as no port, so without
                // this the colon would silently vanish on rebuild.
                uri.rawAuthority?.endsWith(":") == true ||
                uri.rawQuery != null ||
                uri.fragment != null

        // DNS limits: one label at most 63 chars, the whole
        // name at most 253. An overlong name saves fine today
        // and only fails at first connect. IP literals (the
        // colon form) are not DNS names and skip the check.
        // A host made only of numbers must be a plain dotted
        // quad: the integer (2130706433), hex (0x7f000001),
        // and leading-zero (0177.0.0.1) spellings name
        // different addresses to different resolvers — some
        // read them as an address, some as a DNS name — so
        // the client could land on a host other than the one
        // typed, bearer token included.
        private fun isResolvableHostShape(host: String): Boolean {
            if (':' in host) return true
            val labels = host.split('.')
            if (host.length > 253 || labels.any { it.length !in 1..63 }) return false
            return !labels.all { isNumericLabel(it) } || parseIpv4Octets(host) != null
        }

        private fun parseServerUri(raw: String): URI? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            val ascii = withAsciiHost(withScheme) ?: return null
            val uri =
                try {
                    URI(ascii)
                } catch (ignored: Exception) {
                    return null
                }
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (uri.host.isNullOrBlank()) return null
            return uri
        }

        private fun normalizePath(path: String): String? =
            when (path) {
                "", "/" -> ""
                "/mcp", "/mcp/" -> "/mcp"
                else -> null
            }

        /**
         * The bearer token as it may be sent in the
         * `Authorization` header, or null when it may not be
         * sent at all. A pasted token often carries surrounding
         * whitespace, so that is trimmed first. What remains
         * must be non-empty, bounded, and visible ASCII only
         * (0x21-0x7E, the shape real tokens take): internal
         * spaces, controls, or non-ASCII would make the
         * platform header writer throw out of a call that
         * promises never to throw, a CRLF would inject extra
         * header lines, and an unbounded value bloats every
         * request. The client drops an unusable token and
         * calls without it; the settings dialog refuses to
         * save one, so a bad paste is named at entry instead
         * of surfacing later as a silent auth failure.
         */
        fun usableBearerToken(raw: String): String? {
            val token = raw.trim()
            val usable =
                token.isNotEmpty() &&
                    token.length <= MAX_BEARER_TOKEN_CHARS &&
                    token.all { it.code in 0x21..0x7E }
            return if (usable) token else null
        }

        /** Configured means enabled AND holding a usable server URL. */
        fun isConfigured(config: McpConfig): Boolean = config.enabled && normalizeServerUrl(config.serverUrl) != null

        // Literal private IPv4 only: a prefix check would also
        // match public hostnames such as 10.evil.example or
        // 192.168.evil.example, sending the bearer token over
        // plaintext HTTP to whoever registers that name.
        private fun isLocalHost(host: String): Boolean {
            if (host == "localhost") return true
            // IPv6 literal, bracketed or not depending on the
            // URI implementation.
            val bare = host.removeSurrounding("[", "]")
            if (':' in bare) return isLocalIpv6(bare)
            val octets = parseIpv4Octets(host) ?: return false
            return isLocalIpv4(octets)
        }
    }
}

// The URL with a unicode (IDN) host converted to its
// punycode A-label form, or null when the host cannot
// be converted safely. URI parses a unicode host as
// host=null, so without this the same server typed in
// punycode worked and typed in unicode was refused.
// java.net.IDN is IDNA2003-transitional: ß maps to "ss",
// final sigma ς to σ, and ZWJ/ZWNJ are dropped, where
// the modern UTS46 non-transitional name is a different
// punycode label — converting those four would point
// the client (bearer token included) at a host other
// than the one typed, so they refuse instead and the
// punycode form remains the way to name that server.
// Only the host is touched: userinfo, port, and path
// pass through for the caller's own judgement, and an
// IP literal or plain ASCII host is returned as-is.
private fun withAsciiHost(url: String): String? {
    val authorityStart = url.indexOf("://") + 3
    val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
    val end = if (authorityEnd >= 0) authorityEnd else url.length
    val authority = url.substring(authorityStart, end)
    val hostStart = authority.lastIndexOf('@') + 1
    val hostPort = authority.substring(hostStart)
    if (hostPort.startsWith("[")) return url
    val host = hostPort.substringBefore(':')
    if (host.all { it.code < 0x80 }) return url
    if (host.any { it in "ßς\u200C\u200D" }) return null
    val ascii =
        try {
            IDN.toASCII(host)
        } catch (ignored: IllegalArgumentException) {
            return null
        }
    if (ascii.isEmpty() || ascii.any { it.code >= 0x80 }) return null
    val prefix = url.substring(0, authorityStart + hostStart)
    val suffix = url.substring(authorityStart + hostStart + host.length)
    return prefix + ascii + suffix
}

// One host label as a number: plain decimal digits, or
// the 0x hex form some resolvers also read as an address
// part. The host is already lowercased by the caller.
private fun isNumericLabel(label: String): Boolean {
    if (label.all { it in '0'..'9' }) return true
    if (!label.startsWith("0x") || label.length <= 2) return false
    return label.drop(2).all { it in '0'..'9' || it in 'a'..'f' }
}

// The ":port" suffix to store, or "" when there is no
// port to name: none typed, or the scheme's own default
// (https 443, http 80), which names the same server.
private fun portSuffix(
    scheme: String,
    port: Int,
): String {
    val defaultPort = if (scheme == "https") 443 else 80
    return if (port == -1 || port == defaultPort) "" else ":$port"
}

// Loopback, the 0.0.0.0/8 "this host on this network"
// range (the address a dev server log prints; as a
// literal it can only reach this device or fail, never
// a remote host), plus all three RFC 1918 private
// ranges; 172.16.0.0/12 is only 172.16-172.31 in the
// second octet, the rest of 172/8 is public.
private fun isLocalIpv4(octets: List<Int>): Boolean =
    octets[0] == 0 ||
        octets[0] == 127 ||
        octets[0] == 10 ||
        (octets[0] == 172 && octets[1] in 16..31) ||
        (octets[0] == 192 && octets[1] == 168)

// IPv6 counterparts of the IPv4 judgement: ::
// unspecified (the 0.0.0.0 counterpart) and ::1
// loopback, fc00::/7 unique-local (the private range;
// link-local fe80::/10 stays out, like 169.254.0.0/16),
// and an IPv4-mapped literal (::ffff:a.b.c.d, either
// tail form) judged by the address inside it. Judged
// on the parsed groups, so compressed, expanded, and
// leading-zero spellings of one address agree.
private fun isLocalIpv6(host: String): Boolean {
    val groups = parseIpv6Groups(host) ?: return false
    if (groups.all { it == 0 }) return true
    if (groups.dropLast(1).all { it == 0 } && groups.last() == 1) return true
    if (groups[0] in 0xFC00..0xFDFF) return true
    val mapped = groups.take(5).all { it == 0 } && groups[5] == 0xFFFF
    if (!mapped) return false
    val octets =
        listOf(
            groups[6] shr 8,
            groups[6] and 0xFF,
            groups[7] shr 8,
            groups[7] and 0xFF,
        )
    return isLocalIpv4(octets)
}

// The eight 16-bit groups of an IPv6 literal, or null
// when it is not one. A zone suffix (%eth0) is rejected
// by normalizeServerUrl before this runs; setting it
// aside here keeps the judgement address-only if a
// zoned host ever reaches it another way. An embedded
// IPv4 tail counts as the last two groups.
private fun parseIpv6Groups(host: String): List<Int>? {
    var body = host.substringBefore('%')
    var tail = emptyList<Int>()
    if ('.' in body) {
        val lastColon = body.lastIndexOf(':')
        if (lastColon < 0) return null
        val octets = parseIpv4Octets(body.substring(lastColon + 1)) ?: return null
        tail =
            listOf(
                (octets[0] shl 8) or octets[1],
                (octets[2] shl 8) or octets[3],
            )
        body = body.substring(0, lastColon)
        if (body.endsWith(":")) body += ":"
    }
    return joinIpv6Halves(body, tail)
}

private fun joinIpv6Halves(
    body: String,
    tail: List<Int>,
): List<Int>? {
    val halves = body.split("::")
    if (halves.size > 2) return null
    val left = parseIpv6Part(halves[0]) ?: return null
    if (halves.size == 1) {
        return (left + tail).takeIf { it.size == 8 }
    }
    val right = parseIpv6Part(halves[1]) ?: return null
    val explicit = left.size + right.size + tail.size
    if (explicit > 7) return null
    return left + List(8 - explicit) { 0 } + right + tail
}

private fun parseIpv6Part(part: String): List<Int>? {
    if (part.isEmpty()) return emptyList()
    return part.split(':').map { group ->
        if (group.length !in 1..4) return null
        if (!group.all { it in '0'..'9' || it in 'a'..'f' }) return null
        group.toInt(16)
    }
}

private fun parseIpv4Octets(host: String): List<Int>? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets =
        parts.map { part ->
            // No leading zeros: some resolvers read them
            // as octal, so 010.0.0.1 is not 10.0.0.1.
            if (part.isEmpty() || part.length > 3) return null
            if (part.length > 1 && part[0] == '0') return null
            if (!part.all { it.isDigit() }) return null
            part.toInt().takeIf { it <= 255 } ?: return null
        }
    return octets
}
