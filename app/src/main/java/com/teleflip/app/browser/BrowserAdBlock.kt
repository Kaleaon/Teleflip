package com.teleflip.app.browser

import java.net.URI

/**
 * Ad/tracker blocking rules (Via-browser parity), kept pure so
 * the matching is unit-testable without a WebView.
 *
 * Host-suffix matching against a short list of well-known ad
 * and tracker domains: a request is blocked only when its host
 * is a listed domain or a subdomain of one. The main frame is
 * never blocked (Joe tapped that link on purpose), and neither
 * is anything same-site with the page being viewed, so a site
 * serving its own assets from a listed-looking subdomain keeps
 * working. No path heuristics — predictable beats clever here.
 */
object BrowserAdBlock {
    private val BLOCKED_HOSTS =
        setOf(
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "googletagmanager.com",
            "google-analytics.com",
            "amazon-adsystem.com",
            "adsrvr.org",
            "adnxs.com",
            "criteo.com",
            "outbrain.com",
            "taboola.com",
            "scorecardresearch.com",
            "quantserve.com",
            "moatads.com",
            "rubiconproject.com",
            "pubmatic.com",
            "openx.net",
            "smartadserver.com",
            "advertising.com",
            "connect.facebook.net",
        )

    /** Whether a subresource request should be answered empty. */
    fun shouldBlock(
        url: String,
        pageUrl: String?,
        enabled: Boolean,
        isForMainFrame: Boolean,
    ): Boolean {
        if (!enabled || isForMainFrame) return false
        val host = hostOf(url) ?: return false
        if (BLOCKED_HOSTS.none { host == it || host.endsWith(".$it") }) return false
        val pageHost = pageUrl?.let { hostOf(it) } ?: return true
        return host != pageHost && !host.endsWith(".$pageHost") && !pageHost.endsWith(".$host")
    }

    private fun hostOf(url: String): String? =
        try {
            URI(url).host?.lowercase()?.removePrefix("www.")
        } catch (ignored: Exception) {
            null
        }
}
