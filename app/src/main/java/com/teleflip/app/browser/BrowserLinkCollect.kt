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
 * to scroll. Now both collects answer to
 * the same generation, and a reader count
 * applies only while its generation is
 * current, reader mode is still on, and
 * the browser is still there to hear it.
 * Nothing new is stored or logged;
 * private-mode and mini-app sessions
 * follow the same rule.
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
}
