// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Visited-history updates for same-document route
 * changes, kept pure so the recording rules are
 * unit-testable without a WebView.
 *
 * History was written only when a page finished
 * loading, but a single-page app changing route
 * with pushState/replaceState (or a hash route)
 * never finishes a new load, so those pages never
 * reached history and Back-then-History could not
 * find them. The platform reports them through
 * doUpdateVisitedHistory instead.
 *
 * That callback also fires for ordinary full
 * navigations and reloads, which onPageFinished
 * already records (and which may still fail onto
 * the error page), so only a genuine
 * same-document move is recorded here: not a
 * reload, not the page already recorded, not the
 * navigation still loading, and same origin as
 * the recorded page — pushState cannot leave its
 * origin, so anything else is a load in progress,
 * not a route change. Private mode, mini-apps,
 * view-source, and the error page are gated by
 * the caller, exactly as for a finished page.
 */
object BrowserVisitedHistory {
    /**
     * Whether a visited-history update for [url]
     * should be written to history now, given the
     * last URL recorded ([lastRecordedUrl]) and the
     * full navigation still loading ([pendingUrl]),
     * if any.
     */
    fun shouldRecord(
        url: String?,
        isReload: Boolean,
        lastRecordedUrl: String?,
        pendingUrl: String?,
    ): Boolean {
        if (isReload || url.isNullOrBlank()) return false
        if (url == lastRecordedUrl || url == pendingUrl) return false
        val origin = originOf(url) ?: return false
        val lastOrigin = lastRecordedUrl?.let(::originOf) ?: return false
        return origin == lastOrigin
    }

    /**
     * The origin (scheme and authority, lowercased)
     * of an http/https [url], or null for anything
     * else. A host with no dot is refused: the
     * history store normalises such a URL into a
     * search, so recording it would write a page
     * Joe never visited.
     */
    private fun originOf(url: String): String? {
        if (url.any { it.isISOControl() || it == ' ' }) return null
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val authority =
            url.substring(schemeEnd + 3)
                .takeWhile { it != '/' && it != '?' && it != '#' }
                .substringAfterLast('@')
                .lowercase()
        val host = authority.substringBefore(':')
        if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return null
        return "$scheme://$authority"
    }
}
