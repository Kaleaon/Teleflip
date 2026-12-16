// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Same-document visited history, owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * Tracks the last URL written to history and the
 * full navigation still loading, so a route change
 * inside a single-page app is recorded once while
 * ordinary navigations stay with onPageFinished
 * (see [BrowserVisitedHistory] for the rules). The
 * address bar is never touched here: it only fills
 * when Joe chooses Edit address — from the
 * WebView's current URL, route changes included —
 * so text he is typing can never be clobbered and
 * focus never moves. A route's title arrives
 * through onReceivedTitle, which already refreshes
 * the history head.
 */
class BrowserVisitedHistoryController {
    private var lastRecordedUrl: String? = null
    private var pendingUrl: String? = null

    /** A full navigation started: its finish records it, not this. */
    fun onPageStarted(url: String?) {
        pendingUrl = url
    }

    /** A page finished: it is the reference route changes move from. */
    fun onPageFinished(url: String?) {
        pendingUrl = null
        if (url != null) lastRecordedUrl = url
    }

    /**
     * The visited URL moved without a page load.
     * True when the caller should write [url] to
     * history; it is then the last recorded URL, so
     * a repeated update for it records nothing.
     */
    fun onUpdateVisitedHistory(
        url: String?,
        isReload: Boolean,
    ): Boolean {
        if (!BrowserVisitedHistory.shouldRecord(url, isReload, lastRecordedUrl, pendingUrl)) return false
        lastRecordedUrl = url
        return true
    }
}
