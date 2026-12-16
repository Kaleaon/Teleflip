// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Cookie-flush rules, kept pure so they are
 * unit-testable without a WebView.
 *
 * Cookies live in memory until the platform
 * writes them to persistent storage, and
 * nothing ever asked it to: no flush call
 * existed anywhere. The browser runs in its
 * own `:browser` process, which Android may
 * kill in the background on a low-memory Go
 * handset, so a login cookie set minutes
 * earlier could simply be gone on return —
 * the page stack now survives that kill
 * (see [BrowserSavedState]), but the sign-in
 * behind it did not. Flushing when the
 * browser pauses, and when a page finishes
 * loading, puts the cookies on disk while
 * there is still a process to do it.
 *
 * One session never triggers the flush: any
 * session where private mode was used at
 * any point, even if it is off again by
 * flush time — private browsing must not be
 * what writes its cookies to disk. Mini-app
 * sessions do flush: cookies are re-enabled
 * there on purpose, private mode is never
 * offered there, and a mini app's sign-in
 * deserves the same survival as a page's.
 * With cookies turned off there is nothing
 * new to write, so the flush is skipped.
 */
object BrowserCookieFlush {
    /**
     * Whether this session may flush cookies
     * to persistent storage: never after
     * private mode was used, and only while
     * cookies are accepted at all.
     */
    fun shouldFlush(
        privateModeUsed: Boolean,
        cookiesAccepted: Boolean,
    ): Boolean = !privateModeUsed && cookiesAccepted
}
