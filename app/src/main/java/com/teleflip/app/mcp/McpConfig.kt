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
        /**
         * Normalise a user-typed server address to the base URL the client
         * posts to (with `/mcp` appended by [McpClient] when absent).
         *
         * - blank → null
         * - no scheme → `https://` is prepended (never silently `http://`)
         * - `http://` is allowed only for a local host (`localhost`,
         *   `10.*`, `192.168.*`) — the dev-server case
         * - a path other than ``, `/` or `/mcp` → null (the client owns
         *   the path); a query or fragment → null
         * - trailing `/` is stripped; a trailing `/mcp` is kept
         */
        fun normalizeServerUrl(raw: String): String? {
            val uri = parseServerUri(raw) ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (host.isBlank()) return null
            if (uri.rawQuery != null || uri.fragment != null) return null
            if (scheme == "http" && !isLocalHost(host)) return null
            val normalizedPath = normalizePath(uri.path ?: "") ?: return null
            val port = if (uri.port == -1) "" else ":${uri.port}"
            return "$scheme://$host$port$normalizedPath"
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

        /** Configured means enabled AND holding a usable server URL. */
        fun isConfigured(config: McpConfig): Boolean = config.enabled && normalizeServerUrl(config.serverUrl) != null

        private fun isLocalHost(host: String): Boolean = host == "localhost" || host.startsWith("10.") || host.startsWith("192.168.")
    }
}
