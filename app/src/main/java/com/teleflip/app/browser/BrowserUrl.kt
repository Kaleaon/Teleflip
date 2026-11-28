package com.teleflip.app.browser

import java.net.URLEncoder

/**
 * Normalises raw address-bar text into a URL the WebView can load.
 *
 * - `example.com` -> `https://example.com`
 * - `https://example.com` / `http://example.com` -> unchanged
 * - bare search text (spaces, or no dot) -> a search URL
 * - blank input -> null (caller shows an error, loads nothing)
 */
object BrowserUrl {
    private const val SEARCH_BASE = "https://duckduckgo.com/?q="

    fun normalize(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.contains(' ') || !text.contains('.')) {
            return SEARCH_BASE + URLEncoder.encode(text, Charsets.UTF_8.name())
        }
        return if (text.contains("://")) text else "https://$text"
    }
}
