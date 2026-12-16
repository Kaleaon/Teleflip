// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Browser link-collect rules, kept pure so
 * they are unit-testable without a WebView.
 *
 * Counting a page's links is asynchronous:
 * the count arrives whenever the page
 * answers, which may be after Joe has
 * already moved on. The link-mode collect
 * was guarded by a generation token, but
 * the reader-mode collect was not — its
 * callback applied whatever count arrived,
 * whenever it arrived. Toggling reader
 * mode back off, following a bookmark or
 * history row, or a page finishing in the
 * meantime all invalidated the token, yet
 * the stale reader count still landed on
 * the new page: it overwrote the link
 * count, reset the highlighted link to
 * the first one under Joe's D-pad, and a
 * stale zero dropped link-jump mode back
 * to scroll. The page-finished collect in
 * the light-mode controller was the last
 * unguarded one: its count landed even
 * after the page was superseded, light or
 * reader mode was toggled, or the browser
 * was finishing. Now every collect answers
 * to the same generation, and a count
 * applies only while its generation is
 * current, the mode it counted for still
 * holds, and the browser is still there
 * to hear it. Nothing new is stored or
 * logged; private-mode and mini-app
 * sessions follow the same rule.
 */
object BrowserLinkCollect {
    /**
     * Whether a collect that started in
     * generation [started] may still
     * speak: only while no newer page,
     * toggle, or teardown has moved the
     * generation on.
     */
    fun isCurrent(
        started: Int,
        current: Int,
    ): Boolean = started == current

    /**
     * Whether a reader-mode link count
     * may be applied: its generation is
     * current, reader mode is still on
     * for the page it counted, and the
     * Activity is neither finishing nor
     * destroyed.
     */
    fun shouldApplyReaderCount(
        started: Int,
        current: Int,
        readerModeOn: Boolean,
        activityGone: Boolean,
    ): Boolean = isCurrent(started, current) && readerModeOn && !activityGone

    /**
     * Whether a page-finished link count
     * may be applied: its generation is
     * current, light mode has not since
     * come on (its page counts zero links
     * by design, and the reload it starts
     * finishes with its own collect), and
     * the Activity is neither finishing
     * nor destroyed.
     */
    fun shouldApplyPageCount(
        started: Int,
        current: Int,
        lightModeOn: Boolean,
        activityGone: Boolean,
    ): Boolean = isCurrent(started, current) && !lightModeOn && !activityGone
}
