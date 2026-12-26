package com.teleflip.app.mcp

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
         *   loopback, and the RFC 1918 private ranges `10.0.0.0/8`,
         *   `172.16.0.0/12`, `192.168.0.0/16` as literals) — the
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
         * - a host label over 63 chars or a host over 253 → null
         *   (DNS can never resolve it)
         * - a path other than ``, `/` or `/mcp` → null (the client owns
         *   the path); a query or fragment → null
         * - trailing `/` is stripped; a trailing `/mcp` is kept
         */
        fun normalizeServerUrl(raw: String): String? {
            val uri = parseServerUri(raw) ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase()?.removeSuffix(".") ?: return null
            if (host.isBlank() || !isResolvableHostShape(host)) return null
            if (hasRejectedParts(uri)) return null
            if (scheme == "http" && !isLocalHost(host)) return null
            val normalizedPath = normalizePath(uri.path ?: "") ?: return null
            val port = if (uri.port == -1) "" else ":${uri.port}"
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
        private fun isResolvableHostShape(host: String): Boolean {
            if (':' in host) return true
            return host.length <= 253 && host.split('.').all { it.length in 1..63 }
        }

        private fun parseServerUri(raw: String): URI? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            val uri =
                try {
                    URI(withScheme)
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
            // IPv6 loopback, bracketed or not depending on the
            // URI implementation; expanded zero forms included.
            val bare = host.removeSurrounding("[", "]")
            if (bare == "::1" || bare == "0:0:0:0:0:0:0:1") return true
            val octets = parseIpv4Octets(host) ?: return false
            // Loopback plus all three RFC 1918 private ranges;
            // 172.16.0.0/12 is only 172.16-172.31 in the second
            // octet, the rest of 172/8 is public.
            return octets[0] == 127 ||
                octets[0] == 10 ||
                (octets[0] == 172 && octets[1] in 16..31) ||
                (octets[0] == 192 && octets[1] == 168)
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
    }
}
