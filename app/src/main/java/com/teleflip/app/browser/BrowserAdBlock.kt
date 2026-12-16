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
    private const val WWW_PREFIX = "www."
    private const val WWW_PREFIX_LENGTH = WWW_PREFIX.length

    private val BLOCKED_HOSTS: Array<String> =
        arrayOf(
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
        return shouldBlockHost(host, pageUrl?.let(::hostOf), enabled = true, isForMainFrame = false)
    }

    /** Zero-allocation host-level check for WebView request interception. */
    fun shouldBlockHost(
        host: String?,
        pageHost: String?,
        enabled: Boolean,
        isForMainFrame: Boolean,
    ): Boolean {
        if (!enabled || isForMainFrame || host.isNullOrEmpty()) return false
        val hostStart = hostStartOffset(host)
        return isBlockedHost(host, hostStart) && !isSameSite(host, hostStart, pageHost)
    }

    internal fun hostOf(url: String): String? =
        try {
            URI(url).host
        } catch (ignored: Exception) {
            null
        }

    private fun isBlockedHost(
        host: String,
        hostStart: Int,
    ): Boolean {
        for (i in BLOCKED_HOSTS.indices) {
            if (matchesDomain(host, hostStart, BLOCKED_HOSTS[i], 0)) return true
        }
        return false
    }

    private fun isSameSite(
        host: String,
        hostStart: Int,
        pageHost: String?,
    ): Boolean {
        if (pageHost.isNullOrEmpty()) return false
        val pageStart = hostStartOffset(pageHost)
        return matchesDomain(host, hostStart, pageHost, pageStart) ||
            matchesDomain(pageHost, pageStart, host, hostStart)
    }

    private fun hostStartOffset(host: String): Int =
        if (host.length >= WWW_PREFIX_LENGTH && host.regionMatches(0, WWW_PREFIX, 0, WWW_PREFIX_LENGTH, ignoreCase = true)) {
            WWW_PREFIX_LENGTH
        } else {
            0
        }

    private fun matchesDomain(
        candidate: String,
        candidateStart: Int,
        domain: String,
        domainStart: Int,
    ): Boolean {
        val candidateLen = candidate.length - candidateStart
        val domainLen = domain.length - domainStart
        if (domainLen <= 0 || candidateLen < domainLen) return false
        val suffixStart = candidate.length - domainLen
        return (candidateLen == domainLen || candidate[suffixStart - 1] == '.') &&
            candidate.regionMatches(suffixStart, domain, domainStart, domainLen, ignoreCase = true)
    }
}
