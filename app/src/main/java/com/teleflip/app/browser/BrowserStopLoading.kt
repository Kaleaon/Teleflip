// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Stop-loading rules, kept pure so they are
 * unit-testable without a WebView.
 *
 * Nothing ever called stopLoading: on a slow
 * connection a hung page could only be escaped
 * by Back, which left the page entirely (or
 * closed the browser) instead of keeping what
 * had already loaded. Now a load in progress
 * can be stopped from the LSK menu, and Back
 * stops it first — the behaviour every other
 * browser has — so a second Back is the one
 * that goes back.
 *
 * A page counts as loading from its start
 * until it finishes or reports full progress,
 * whichever comes first: progress reaching 100
 * means the page is usable even if a stray
 * subresource keeps the finish callback waiting,
 * and the error page (whose finish is not
 * reported through the usual path) still ends
 * the loading state the same way.
 */
object BrowserStopLoading {
    /**
     * Whether a load is in progress worth
     * offering to stop: a page started, has not
     * finished, and has not reported full
     * progress. Progress outside 0..100 is
     * clamped by the comparison itself — a
     * negative report still counts as loading,
     * anything at or past 100 does not.
     */
    fun isLoading(
        pageStarted: Boolean,
        lastProgress: Int,
    ): Boolean = pageStarted && lastProgress < FULL_PROGRESS

    /**
     * The title-bar progress label: the percent
     * while loading, blank once full — the exact
     * wording the title bar already showed,
     * moved here so it is tested with the rest.
     */
    fun progressLabel(progress: Int): String = if (progress < FULL_PROGRESS) "$progress%" else ""

    private const val FULL_PROGRESS = 100
}
