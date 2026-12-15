package com.teleflip.app.browser

import java.net.URI

/**
 * View page source (Via-browser parity), kept pure so the
 * URL rules are unit-testable without a WebView.
 *
 * Only a real web page qualifies: http/https with a host.
 * Already viewing source, about:/data:/file: pages, and
 * blank or unparseable addresses return null, so the caller
 * refuses in plain language instead of loading a nested
 * view-source: or something the WebView cannot render as
 * source. The original address is kept verbatim after the
 * prefix — path, query, and fragment included — so Back
 * returns to the page itself.
 */
object BrowserViewSource {
    private const val PREFIX = "view-source:"

    /** The view-source address for [url], or null when it does not qualify. */
    fun viewSourceUrlFor(url: String?): String? {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.startsWith(PREFIX, ignoreCase = true)) return null
        val uri =
            try {
                URI(trimmed)
            } catch (_: Exception) {
                return null
            }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return PREFIX + trimmed
    }

    /** Whether [url] is a view-source page (never written to history). */
    fun isViewSource(url: String?): Boolean = url?.trim()?.startsWith(PREFIX, ignoreCase = true) == true
}
