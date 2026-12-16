// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.WebView

/**
 * A page asking for display and focus,
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers.
 *
 * The move itself stays the Activity's —
 * [focusPage] is its own focus-the-page
 * step, softkeys included — handed in
 * per request with whether the address
 * bar has focus, so this controller never
 * reaches into the chrome. Whether the
 * request may move focus at all is
 * [BrowserFocusRequest]'s call: never
 * out of address typing, never out of
 * fullscreen video. Mini-app and
 * private-mode sessions get the same
 * rule; nothing is stored or logged.
 */
class BrowserFocusRequestController(
    private val webView: WebView,
    private val announce: (String) -> Unit,
) {
    /** The page asked for focus: move it, unless a guard says keep it. */
    fun onRequestFocus(
        addressBarFocused: Boolean,
        fullscreen: Boolean,
        focusPage: () -> Unit,
    ) {
        val decision = BrowserFocusRequest.decision(addressBarFocused, fullscreen, webView.hasFocus())
        if (decision == BrowserFocusRequest.Decision.FOCUS_PAGE) focusPage()
        BrowserFocusRequest.announcement(decision)?.let(announce)
    }
}
